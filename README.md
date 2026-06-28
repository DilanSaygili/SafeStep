# SafeStep

SafeStep is a graduation project developed at Başkent University, Department of Computer Engineering.

The project is a camera-supported smart glasses system designed to assist visually impaired individuals. It detects obstacles and selected objects through a camera-based AI system and sends real-time alerts to an Android mobile application over Bluetooth. The mobile application provides accessible audio feedback using Text-to-Speech.

## Features

- Android mobile application developed with Kotlin
- Bluetooth Classic communication between Android and Raspberry Pi
- Text-to-Speech feedback in Turkish and English
- TalkBack-compatible accessible user interface
- Real-time obstacle detection
- Turkish banknote / coin detection support
- Raspberry Pi based server and detection pipeline
- EdgeTPU-compatible TensorFlow Lite model
- Custom hardware and wearable system design

## Repository Structure

```text
SafeStep/
├── mobile-app/
│   └── Android application
│
├── raspberry-pi/
│   ├── safestep_app_server.py
│   └── yolo_edgetpu_ve_int8_webcam5.py
│
├── model/
│   └── detect_edgetpu.tflite
│
├── docs/
│   └── Project documents, reports, presentations, and visuals
│
├── hardware/
│   └── 3D design files and hardware-related materials
│
├── README.md
├── LICENSE
└── .gitignore
```

## Team Members

- Dilan Saygılı — Mobile application, accessibility features, Bluetooth communication, UI/UX, and 3D enclosure support
- Ata Eren Tekeli — AI model training and object detection
- Mehmet Kaan Yılmam — Hardware integration and Raspberry Pi deployment
- Güneş Gürlek — Mobile-side model experiments, Python script support, and money detection

## Mobile Application

The Android application includes:

- Device selection and Bluetooth connection
- Start / stop control for the glasses system
- Turkish and English language support
- Volume and speech rate controls
- Immediate voice feedback for detected objects
- TalkBack-friendly single-tap and double-tap interaction support
- Connection, power, and usage-time state management

## Raspberry Pi System

The Raspberry Pi side includes:

- RFCOMM Bluetooth server
- JSON-based communication with the Android application
- YOLO detection script execution
- Forwarding detection results to the mobile app
- LED status indicators for Bluetooth and detection states

## Model

The repository includes an EdgeTPU-compatible `.tflite` model file used by the detection script.

> Note: If the model file becomes too large for GitHub in future versions, Git LFS can be used.

## License

This project is licensed under the MIT License.
