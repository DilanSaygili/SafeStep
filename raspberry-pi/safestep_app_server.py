#!/usr/bin/python3

import json
import time
import threading
import traceback
import subprocess
import signal
import os

from bluetooth import BluetoothSocket, RFCOMM
from gpiozero import LED

blue_led=LED(26, active_high=False)
green_led=LED(19, active_high=False)
red_led=LED(13)

def set_bt_ready():
    blue_led.on()
    green_led.off()

def set_detection_running():
    blue_led.off()
    green_led.on()

def set_all_off():
    blue_led.off()
    green_led.off()
RFCOMM_CHANNEL = 1

# =========================
# YOLO (Virtualenv + Args)
# =========================
YOLO_CWD = "/home/baskent/tflite1"
YOLO_VENV_PY = "/home/baskent/tflite1/tflite1-env/bin/python"
YOLO_SCRIPT = "/home/baskent/tflite1/yolo_edgetpu_ve_int8_webcam5.py"

YOLO_CMD = [
    YOLO_VENV_PY,
    YOLO_SCRIPT,
    "--modeldir=Sample_TFLite_model",
    "--graph=detect_edgetpu.tflite",
    "--labels=labelmap.txt",
    "--threshold=0.5",
    "--resolution=640x480",
    "--edgetpu",
]

def build_venv_env():
    """Pass venv-like env vars for robustness."""
    env = os.environ.copy()
    env["VIRTUAL_ENV"] = "/home/baskent/tflite1/tflite1-env"
    env["PATH"] = env["VIRTUAL_ENV"] + "/bin:" + env.get("PATH", "")
    return env

def path_check(send_line):
    """Check critical paths and report missing items to phone."""
    checks = {
        "YOLO_VENV_PY": YOLO_VENV_PY,
        "YOLO_SCRIPT": YOLO_SCRIPT,
        "YOLO_CWD": YOLO_CWD,
        "MODEL_DIR": os.path.join(YOLO_CWD, "Sample_TFLite_model"),
        "LABELS": os.path.join(YOLO_CWD, "labelmap.txt"),
        "GRAPH": os.path.join(YOLO_CWD, "Sample_TFLite_model", "detect_edgetpu.tflite"),
    }
    missing = [f"{k} -> {v}" for k, v in checks.items() if not os.path.exists(v)]
    if missing:
        send_line({"type": "error", "msg": "missing paths", "details": missing})
        return False
    return True


# --------- Runtime state ----------
state = {
    "battery": 87,
    "running": False,
    "lang": "tr",
    "speech_rate": 1.0,
    "volume": 0.8,
}

# Thread-safe sending
_send_lock = threading.Lock()

# YOLO process state
yolo_proc = None
yolo_lock = threading.Lock()


def _safe_json_dumps(obj) -> str:
    return json.dumps(obj, ensure_ascii=False)


def make_sender(sock):
    """Return a thread-safe send_line(text_or_obj) function."""
    def send_line(x):
        try:
            if isinstance(x, (dict, list)):
                payload = _safe_json_dumps(x)
            else:
                payload = str(x)

            data = (payload + "\n").encode("utf-8")

            with _send_lock:
                sock.send(data)
        except Exception as e:
            print("[TX ERROR]", e)
    return send_line


def battery_loop(send_line, stop_evt: threading.Event):
    """Send battery every 10 seconds (demo)."""
    while not stop_evt.is_set():
        time.sleep(10)
        state["battery"] = max(0, state["battery"] - 1)
        send_line({"type": "battery", "battery_percent": state["battery"]})


def read_yolo_output(proc: subprocess.Popen, send_line, stop_evt: threading.Event):
    """
    Read YOLO stdout line by line and forward to phone.
    If a line is JSON -> forward as JSON.
    Else -> forward as yolo_log.
    """
    try:
        if proc.stdout is None:
            send_line({"type": "yolo_log", "line": "No stdout pipe from yolo process"})
            return
        model_ready=False
        camera_ready=False
        for line in proc.stdout:
            if stop_evt.is_set():
                break

            line = (line or "").strip()
            if not line:
                continue
            if "[INFO] Model başarıyla yüklendi" in line:
                model_ready = True

            # If YOLO prints JSON, forward it
            if line.startswith("{") and line.endswith("}"):
                try:
                    obj = json.loads(line)
                    
                    if obj.get("type") == "detector_ready":
                        camera_ready = True
                    if model_ready and camera_ready:
                        set_detection_running()

                    if obj.get("type") == "collision_alert":
                        print("[ALERT]", obj)

                    send_line(obj)
                    continue
                except Exception:
                    pass
                
            
                
            send_line({"type": "yolo_log", "line": line})

    except Exception as e:
        send_line({"type": "yolo_log", "line": f"yolo reader error: {e}"})
        
    set_bt_ready()
   


def start_yolo(send_line, stop_evt: threading.Event):
    """Start YOLO script as subprocess (if not already running)."""
    global yolo_proc

    with yolo_lock:
        if yolo_proc and yolo_proc.poll() is None:
            send_line({"type": "ack", "cmd": "START", "msg": "yolo already running"})
            return

        if not path_check(send_line):
            return

        try:
            env = build_venv_env()
            env["DISPLAY"] = ":0"
            env["XAUTHORITY"] = "/home/baskent/.Xauthority"
            
            yolo_proc = subprocess.Popen(
                YOLO_CMD,
                cwd=YOLO_CWD,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
                bufsize=1,
                universal_newlines=True,
                preexec_fn=os.setsid,
                env=env,
            )
        except Exception as e:
            yolo_proc = None
            set_bt_ready()
            send_line({"type": "error", "msg": f"failed to start yolo: {e}"})
            return
       
        send_line({"type": "ack", "cmd": "START", "msg": "yolo started (venv)"})

        threading.Thread(
            target=read_yolo_output,
            args=(yolo_proc, send_line, stop_evt),
            daemon=True
        ).start()


def stop_yolo(send_line):
    """Stop YOLO subprocess if running."""
    global yolo_proc

    with yolo_lock:
        if not yolo_proc or yolo_proc.poll() is not None:
            yolo_proc = None
            send_line({"type": "ack", "cmd": "STOP", "msg": "yolo not running"})
            return

        try:
            pgid = os.getpgid(yolo_proc.pid)
            os.killpg(pgid, signal.SIGTERM)
            yolo_proc.wait(timeout=3)
        except Exception:
            try:
                pgid = os.getpgid(yolo_proc.pid)
                os.killpg(pgid, signal.SIGKILL)
            except Exception:
                pass

        yolo_proc = None
        send_line({"type": "ack", "cmd": "STOP", "msg": "yolo stopped"})


def handle_cmd(obj: dict, send_line, stop_evt: threading.Event):
    """Process commands from phone."""
    cmd = str(obj.get("cmd", "")).upper()

    if cmd == "PING":
        send_line({"type": "pong"})

    elif cmd == "STATUS":
        send_line({
            "type": "status",
            "running": state["running"],
            "battery_percent": state["battery"],
            "lang": state["lang"],
            "speech_rate": state["speech_rate"],
            "volume": state["volume"],
            "yolo_running": bool(yolo_proc and yolo_proc.poll() is None),
        })

    elif cmd == "SET":
        if "lang" in obj:
            state["lang"] = obj["lang"]
        if "speech_rate" in obj:
            state["speech_rate"] = float(obj["speech_rate"])
        if "volume" in obj:
            state["volume"] = float(obj["volume"])

        send_line({"type": "ack", "cmd": "SET"})

    elif cmd == "START":
        state["running"] = True
     
        start_yolo(send_line, stop_evt)

    elif cmd == "STOP":
        state["running"] = False
      
        stop_yolo(send_line)
        set_bt_ready()

    else:
        send_line({"type": "error", "msg": f"unknown cmd: {cmd}"})


def main():
    red_led.on()
    server = BluetoothSocket(RFCOMM)
    server.bind(("", RFCOMM_CHANNEL))
    server.listen(1)

    print(f"[SafeStep] RFCOMM server listening on channel {RFCOMM_CHANNEL}")
    print("[SafeStep] Pair phone with Raspberry (Bluetooth settings), then connect from app.")
    print(f"[SafeStep] YOLO CWD: {YOLO_CWD}")
    print(f"[SafeStep] YOLO CMD: {' '.join(YOLO_CMD)}")

    client = None
    stop_evt = threading.Event()

    try:
        client, client_info = server.accept()
        print(f"[SafeStep] Connected: {client_info}")

        set_bt_ready()
        send_line = make_sender(client)

        threading.Thread(target=battery_loop, args=(send_line, stop_evt), daemon=True).start()

        buf = b""
        while True:
            chunk = client.recv(1024)
            if not chunk:
                print("[SafeStep] Client disconnected.")
                break

            buf += chunk
            while b"\n" in buf:
                line, buf = buf.split(b"\n", 1)
                text = line.decode("utf-8", errors="ignore").strip()
                if not text:
                    continue

                print("[RX]", text)

                try:
                    obj = json.loads(text)
                    if isinstance(obj, dict):
                        handle_cmd(obj, send_line, stop_evt)
                    else:
                        send_line({"type": "error", "msg": "JSON must be object"})
                except json.JSONDecodeError:
                    send_line({"type": "error", "msg": "invalid JSON"})
                except Exception as e:
                    print("[HANDLE ERROR]", e)
                    traceback.print_exc()
                    send_line({"type": "error", "msg": "server exception"})

    except KeyboardInterrupt:
        print("\n[SafeStep] KeyboardInterrupt: shutting down...")
    finally:
        stop_evt.set()
        set_all_off()
        red_led.off()
        try:
            if yolo_proc and yolo_proc.poll() is None:
                try:
                    pgid = os.getpgid(yolo_proc.pid)
                    os.killpg(pgid, signal.SIGTERM)
                except Exception:
                    pass
        except Exception:
            pass

        try:
            if client:
                client.close()
        except Exception:
            pass
        try:
            server.close()
        except Exception:
            pass

        print("[SafeStep] Closed.")


if __name__ == "__main__":
    main()

