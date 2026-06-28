import os
import sys
import cv2
import time
import json
import argparse
import numpy as np
from threading import Thread
import importlib.util
from collections import defaultdict

# ---------------- VideoStream ----------------
class VideoStream:
    def __init__(self, resolution=(640, 480), framerate=30):
        self.stream = cv2.VideoCapture(0)
        self.stream.set(cv2.CAP_PROP_FOURCC, cv2.VideoWriter_fourcc(*"MJPG"))
        self.stream.set(cv2.CAP_PROP_FRAME_WIDTH, resolution[0])
        self.stream.set(cv2.CAP_PROP_FRAME_HEIGHT, resolution[1])
        self.stream.set(cv2.CAP_PROP_FPS, framerate)
        self.grabbed, self.frame = self.stream.read()
        if not self.stream.isOpened():
            raise RuntimeError("Kamera açılamadı")

        if not self.grabbed or self.frame is None:
            raise RuntimeError("Kameradan ilk frame alınamadı")
        
        self.stopped = False

    def start(self):
        Thread(target=self.update, args=(), daemon=True).start()
        return self

    def update(self):
        while not self.stopped:
            self.grabbed, self.frame = self.stream.read()

    def read(self):
        return self.frame

    def stop(self):
        self.stopped = True
        self.stream.release()


# ---------------- NMS ----------------
def nms(boxes, scores, iou_thresh=0.45):
    if len(boxes) == 0:
        return []

    x1, y1, x2, y2 = boxes[:, 0], boxes[:, 1], boxes[:, 2], boxes[:, 3]
    areas = (x2 - x1) * (y2 - y1)
    order = scores.argsort()[::-1]
    keep = []

    while order.size > 0:
        i = order[0]
        keep.append(i)

        xx1 = np.maximum(x1[i], x1[order[1:]])
        yy1 = np.maximum(y1[i], y1[order[1:]])
        xx2 = np.minimum(x2[i], x2[order[1:]])
        yy2 = np.minimum(y2[i], y2[order[1:]])

        w = np.maximum(0.0, xx2 - xx1)
        h = np.maximum(0.0, yy2 - yy1)
        inter = w * h
        iou = inter / (areas[i] + areas[order[1:]] - inter + 1e-6)

        order = order[np.where(iou <= iou_thresh)[0] + 1]

    return keep


# ---------------- YOLO Decoder ----------------
def decode_yolo(preds, img_w, img_h, num_classes, conf_thresh=0.3):
    out = preds[0].T
    bboxes = out[:, 0:4]
    cls_scores = out[:, 4:4 + num_classes]
    scores = cls_scores.max(axis=1)
    class_ids = cls_scores.argmax(axis=1)

    mask = scores >= conf_thresh
    if not np.any(mask):
        return [], [], []

    bboxes = bboxes[mask]
    scores = scores[mask]
    class_ids = class_ids[mask]

    # YOLO format: (cx, cy, w, h) -> (x1, y1, x2, y2)
    xc = bboxes[:, 0] * img_w
    yc = bboxes[:, 1] * img_h
    w = bboxes[:, 2] * img_w
    h = bboxes[:, 3] * img_h

    boxes_xyxy = np.stack([xc - w / 2, yc - h / 2, xc + w / 2, yc + h / 2], axis=-1)

    # Sınıf bazında NMS — aynı türdeki nesneler ayrı ayrı değerlendirilir
    keep_all = []
    for cls in np.unique(class_ids):
        idx = np.where(class_ids == cls)[0]
        kept = nms(boxes_xyxy[idx], scores[idx])
        keep_all.extend(idx[kept])
    keep_all = sorted(keep_all)
    return boxes_xyxy[keep_all], scores[keep_all], class_ids[keep_all]


# ---------------- Threat Logic ----------------

THREAT_CLASSES = {
 "agac", "araba", "cukur", "insan", "merdiven"
}

LABEL_TR = {
    "agac": "ağaç",
    "araba": "araba",
    "cukur": "çukur",
    "insan": "insan",
    "merdiven": "merdiven",
    "kabartma_yol": "kabartma yol"
}

CLASS_WEIGHT = {
    "cukur": 1.25,
    "merdiven": 1.20,
    "araba": 1.15,
    "insan": 1.10,
    "agac": 1.00
}

MONEY_CLASSES = {
 "5lira", "10lira", "20lira",
 "50lira", "100lira", "200lira",
 "1lira", "10kurus", "25kurus", "50kurus", "5kurus"
}

MONEY_VALUES = {
 "5lira": 5,
 "10lira": 10,
 "20lira": 20,
 "50lira": 50,
 "100lira": 100,
 "200lira": 200,
 "1lira": 1,
 "50kurus": 0.5,
 "25kurus": 0.25,
 "10kurus": 0.10,
 "5kurus": 0.05
}

danger_counter = defaultdict(int)
last_alert_time = defaultdict(float)
last_money_time = 0
MONEY_COOLDOWN = 3.4  # saniye
money_counter=defaultdict(int)

def normalize_label(label: str) -> str:
    return label.strip().lower()

def label_tr(label: str) -> str:
    k = normalize_label(label)
    return LABEL_TR.get(k, k)


# ---------------- Collision Zone ----------------
def get_collision_zone(frame_w, frame_h):
    """
    Kullanıcının önündeki yürüyüş hattını temsil eden trapez bölge.
    Üstte dar, altta geniş.
    """
    return np.array([
        [int(0.40 * frame_w), int(0.55 * frame_h)],  # üst sol
        [int(0.60 * frame_w), int(0.55 * frame_h)],  # üst sağ
        [int(0.75 * frame_w), int(1.00 * frame_h)],  # alt sağ
        [int(0.25 * frame_w), int(1.00 * frame_h)]   # alt sol
    ], dtype=np.int32)

def get_foot_point(x1, y1, x2, y2):
    """
    Nesnenin zemine temas ettiği varsayılan alt-orta nokta.
    """
    foot_x = int((x1 + x2) / 2)
    foot_y = int(y2)
    return foot_x, foot_y

def is_in_collision_zone(x1, y1, x2, y2, frame_w, frame_h):
    zone = get_collision_zone(frame_w, frame_h)
    foot_x, foot_y = get_foot_point(x1, y1, x2, y2)

    inside = cv2.pointPolygonTest(zone, (foot_x, foot_y), False) >= 0
    return inside, (foot_x, foot_y), zone


# ---------------- Nearness ----------------
def is_close_enough(x1, y1, x2, y2, frame_w, frame_h):
    """
    Yakınlık tahmini:
    - bbox alanı yeterince büyük mü?
    - bbox alt noktası ekranın altına yaklaşmış mı?
    """
    box_w = max(1, x2 - x1)
    box_h = max(1, y2 - y1)

    area_ratio = (box_w * box_h) / float(frame_w * frame_h)
    bottom_ratio = y2 / float(frame_h)

    # Daha yakın olunca uyarı versin diye sıkı eşikler
    close_by_area = area_ratio >= 0.10
    close_by_bottom = bottom_ratio >= 0.85

    # İkisi birden sağlanmalı
    return (close_by_area and close_by_bottom), area_ratio, bottom_ratio


def threat_score(x1, y1, x2, y2, frame_w, frame_h, class_name):
    """
    Risk puanı:
    - merkez hattına yakınlık
    - büyük görünme
    - aşağı yakın olma
    - sınıf ağırlığı
    """
    foot_x = (x1 + x2) / 2.0
    center_offset = abs(foot_x - frame_w / 2.0) / (frame_w / 2.0)
    center_bonus = 1.0 - center_offset

    box_w = max(1, x2 - x1)
    box_h = max(1, y2 - y1)
    area_ratio = (box_w * box_h) / float(frame_w * frame_h)
    bottom_ratio = y2 / float(frame_h)

    score = (
        0.35 * center_bonus +
        0.35 * min(area_ratio / 0.18, 1.0) +
        0.30 * bottom_ratio
    )

    score *= CLASS_WEIGHT.get(class_name, 1.0)
    score = min(score, 1.0)

    return round(score, 3), area_ratio, bottom_ratio


# ---------------- Main ----------------
def main():
    global last_money_time

    # PERFORMANCE MODE
    performance_mode = False
    safe_corridor_prev_state = None
    last_kabartma_time = 0
    last_obstacle_time = 0
    KABARTMA_TIMEOUT = 2.0
    OBSTACLE_TIMEOUT = 3.0

    parser = argparse.ArgumentParser()
    parser.add_argument('--modeldir', required=True)
    parser.add_argument('--graph', default='detect.tflite')
    parser.add_argument('--labels', default='labelmap.txt')
    parser.add_argument('--threshold', default=0.5, type=float)
    parser.add_argument('--resolution', default='640x480')
    parser.add_argument('--edgetpu', action='store_true')
    parser.add_argument('--targetfps', default=15, type=float)
    args = parser.parse_args()

    # TFLite Runtime / TensorFlow Lite seçimi
    pkg = importlib.util.find_spec('tflite_runtime')
    if pkg:
        from tflite_runtime.interpreter import Interpreter, load_delegate
    else:
        from tensorflow.lite.python.interpreter import Interpreter, load_delegate

    # Dosya yolları
    model_path = os.path.join(os.getcwd(), args.modeldir, args.graph)
    label_path = os.path.join(os.getcwd(), args.modeldir, args.labels)

    with open(label_path, 'r') as f:
        labels = [line.strip() for line in f.readlines() if line.strip() != '???']

    # Interpreter başlatma
    try:
        delegates = [load_delegate('libedgetpu.so.1')] if args.edgetpu else []
        interpreter = Interpreter(model_path=model_path, experimental_delegates=delegates)
        interpreter.allocate_tensors()
        print(f"[INFO] Model başarıyla yüklendi. EdgeTPU Modu: {args.edgetpu}", flush=True)
    except Exception as e:
        print(f"[HATA] Interpreter başlatılamadı: {e}", flush=True)
        sys.exit(1)

    input_details = interpreter.get_input_details()
    output_details = interpreter.get_output_details()
    in_h, in_w = input_details[0]['shape'][1], input_details[0]['shape'][2]
    input_dtype = input_details[0]['dtype']

    # Kamera
    colors = np.random.randint(0, 255, size=(len(labels), 3), dtype=np.uint8)
    resW, resH = map(int, args.resolution.split('x'))
    vs = VideoStream(resolution=(resW, resH), framerate=30).start()
    time.sleep(1.0)
    test_frame = vs.read()
    if test_frame is None:
        raise RuntimeError("Kamera hazır değil, frame alınamadı")

    print(json.dumps({"type": "detector_ready"}, ensure_ascii=False), flush=True)

    # FPS limiti
    target_fps = args.targetfps
    frame_time = 1.0 / target_fps

    while True:
        loop_start = time.time()

        frame = vs.read()
        frame=cv2.flip(frame,-1)
        if frame is None:
            continue

        # ===== PERFORMANCE CORRIDOR =====
        corridor_x1 = int(resW * 0.25)
        corridor_x2 = int(resW * 0.75)

        # --- Ön işleme ---
        frame_rgb = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
        input_data = cv2.resize(frame_rgb, (in_w, in_h))

        if input_dtype == np.float32:
            input_data = input_data.astype(np.float32) / 255.0
        elif input_dtype == np.int8:
            input_data = (input_data.astype(np.int16) - 128).astype(np.int8)
        else:
            input_data = input_data.astype(np.uint8)

        input_data = np.expand_dims(input_data, axis=0)

        # --- Inference ---
        interpreter.set_tensor(input_details[0]['index'], input_data)
        interpreter.invoke()

        # --- Çıktı işleme ---
        preds = interpreter.get_tensor(output_details[0]['index'])
        if output_details[0]['quantization'][0] > 0:
            s, z = output_details[0]['quantization']
            preds = (preds.astype(np.float32) - z) * s

        boxes, scores, cls_ids = decode_yolo(preds, resW, resH, len(labels), args.threshold)

        current_seen_keys = set()
        best_threat = None
        
        money_detections = [] # ---------------- EKLENEN (PARA TESPİTİ) ----------------

        # Collision zone çiz
        zone = get_collision_zone(resW, resH)
        cv2.polylines(frame, [zone], isClosed=True, color=(255, 255, 0), thickness=2)

        for i in range(len(boxes)):
            x1, y1, x2, y2 = map(int, boxes[i])
            cid = int(cls_ids[i])
            conf = float(scores[i])

            raw_label = labels[cid]
            norm_label = normalize_label(raw_label)
            tr_label = label_tr(raw_label)

            # ===== kabartma yol algılandı mı =====
            if norm_label == "kabartma_yol":
                last_kabartma_time = time.time()

            color = [int(c) for c in colors[cid]]
            
            if norm_label in MONEY_CLASSES:
                money_counter[norm_label] += 1
                # 5 frame üst üste görülünce ekle
                if money_counter[norm_label] >= 3:
                    money_detections.append(norm_label)


            # Her nesneyi çiz
            cv2.rectangle(frame, (x1, y1), (x2, y2), color, 2)
            label_text = f"{raw_label}: {int(conf * 100)}%"
            (tw, th), _ = cv2.getTextSize(label_text, cv2.FONT_HERSHEY_SIMPLEX, 0.5, 2)

            y_text_top = max(y1 - th - 10, 0)
            cv2.rectangle(frame, (x1, y_text_top), (x1 + tw, y1), color, -1)
            cv2.putText(frame, label_text, (x1, y1 - 5),
                        cv2.FONT_HERSHEY_SIMPLEX, 0.5, (255, 255, 255), 2)

            # Kabartma yol, güvenli koridoru aktif etmek için kullanılır;
            # engel/risk hesabına sokulmaz.
            if norm_label == "kabartma_yol":
                continue

            # Sadece tehdit sınıfları (para sınıfları risk hesabına dahil değil)
            if norm_label not in THREAT_CLASSES:
                continue

            # Alt orta nokta ve collision zone kontrolü
            in_zone, foot_pt, _ = is_in_collision_zone(x1, y1, x2, y2, resW, resH)
            foot_x, foot_y = foot_pt

            # foot point çiz
            cv2.circle(frame, (foot_x, foot_y), 5, (0, 0, 255), -1)

            if not in_zone:
                continue

            # Yakınlık kontrolü
            close_ok, area_ratio, bottom_ratio = is_close_enough(x1, y1, x2, y2, resW, resH)
            if not close_ok:
                continue

            # ===== corridor içi tehlike kontrol =====
            in_corridor = (x1 < corridor_x2 and x2 > corridor_x1)

            if in_corridor:
                last_obstacle_time = time.time()
            
            # Risk puanı
            risk, area_ratio, bottom_ratio = threat_score(
                x1, y1, x2, y2, resW, resH, norm_label
            )

            obj_key = norm_label
            current_seen_keys.add(obj_key)
            danger_counter[obj_key] += 1

            # Riskli nesneyi kırmızı vurgula
            cv2.rectangle(frame, (x1, y1), (x2, y2), (0, 0, 255), 3)
            cv2.putText(frame, f"RISK {tr_label} ({risk:.2f})", (x1, max(20, y1 - 20)),
                        cv2.FONT_HERSHEY_SIMPLEX, 0.6, (0, 0, 255), 2)

            cand = {
                "key": obj_key,
                "label_key": norm_label,
                "label_tr": tr_label,
                "confidence": round(conf, 3),
                "risk_score": risk,
                "area_ratio": round(area_ratio, 3),
                "bottom_ratio": round(bottom_ratio, 3),
                "bbox": [x1, y1, x2, y2],
                "foot_point": [foot_x, foot_y]
            }

            if best_threat is None or cand["risk_score"] > best_threat["risk_score"]:
                best_threat = cand
                
        # ---------------- 🔥 PARA MODU ----------------
        if len(money_detections) > 0:
            now = time.time()

            if now - last_money_time >= MONEY_COOLDOWN:
                last_money_time = now

                total_money = sum(MONEY_VALUES.get(m, 0) for m in money_detections)

                # 🔥 TEK / ÇOKLU AYRIMI
                if len(money_detections) == 1:
                    money_name = money_detections[0]
                    message = money_name.replace("lira", " lira")
                else:
                    message = f"Toplam {total_money} TL"

                print(json.dumps({
                    "type": "money_detected",
                    "detected": money_detections,
                    "total": total_money,
                    "message_tr": message,
                    "ts": int(now)
                }, ensure_ascii=False), flush=True)

        # Para varsa bu frame'de threat uyarisi uygulamaya gonderilmez.
        # Goruntu akisi yine devam eder.
        money_present = len(money_detections) > 0

        # ------------------------------------------------

        # ===== PERFORMANCE MODE LOGIC =====
        now = time.time()

        kabartma_active = (now - last_kabartma_time) < KABARTMA_TIMEOUT
        obstacle_recent = (now - last_obstacle_time) < OBSTACLE_TIMEOUT

        if kabartma_active:
            if obstacle_recent:
                performance_mode = False
            else:
                performance_mode = True
        else:
            performance_mode = False

        # Guvenli koridor durum degisimini sadece lokal takip et.
        # JSON gonderimi kapatildi (kabartma_yol sesli uyarisini tetiklememesi icin).
        safe_corridor_active = performance_mode
        if safe_corridor_prev_state is None or safe_corridor_active != safe_corridor_prev_state:
            safe_corridor_prev_state = safe_corridor_active

        # O frame'de görülmeyenleri sıfırla
        for k in list(danger_counter.keys()):
            if k not in current_seen_keys:
                danger_counter[k] = 0
        # Para sayaçlarını temizle
        current_money_labels = set()
        for i in range(len(boxes)):
            norm_label = normalize_label(labels[int(cls_ids[i])])
            if norm_label in MONEY_CLASSES:
                current_money_labels.add(norm_label)

        for k in list(money_counter.keys()):
            if k not in current_money_labels:
                money_counter[k] = 0

        # Sadece en tehlikeli nesne için uyarı
        if best_threat is not None and not money_present:
            k = best_threat["key"]
            now = time.time()

            stable_enough = danger_counter[k] >= 5
            cooldown_ok = (now - last_alert_time[k]) >= 2.5

            if stable_enough and cooldown_ok:
                last_alert_time[k] = now

                print(json.dumps({
                    "type": "collision_alert",
                    "label_key": best_threat["label_key"],
                    "label_tr": best_threat["label_tr"],
                    "confidence": best_threat["confidence"],
                    "risk_score": best_threat["risk_score"],
                    "area_ratio": best_threat["area_ratio"],
                    "bottom_ratio": best_threat["bottom_ratio"],
                    "foot_point": best_threat["foot_point"],
                    "message_tr": f"Dikkat, önünde {best_threat['label_tr']} var",
                    "ts": int(now)
                }, ensure_ascii=False), flush=True)

        # ===== FPS AYAR =====
        if performance_mode:
            frame_time = 1.0 / 4.0
        else:
            frame_time = 1.0 / 10.0

        # --- FPS sınırlama ---
        elapsed = time.time() - loop_start
        remaining = frame_time - elapsed
        if remaining > 0:
            time.sleep(remaining)

        total_loop = time.time() - loop_start
        real_fps = 1.0 / total_loop if total_loop > 0 else 0.0

        cv2.putText(frame, f"FPS: {real_fps:.1f}", (20, 40),
                    cv2.FONT_HERSHEY_SIMPLEX, 1, (0, 255, 0), 2)

        # ===== MODE TEXT =====
        mode_text = "PERFORMANCE" if performance_mode else "FULL"
        cv2.putText(frame, mode_text, (20, 80),
                    cv2.FONT_HERSHEY_SIMPLEX, 1,
                    (0,255,255) if performance_mode else (0,255,0), 2)

        # ===== CORRIDOR ÇİZ =====
        cv2.rectangle(frame, (corridor_x1, 0), (corridor_x2, resH), (0,255,255), 2)
        cv2.imshow("EdgeTPU & INT8 YOLO Detector", frame)

        if cv2.waitKey(1) & 0xFF == ord('q'):
            break

    vs.stop()
    cv2.destroyAllWindows()


if __name__ == '__main__':
    main()
