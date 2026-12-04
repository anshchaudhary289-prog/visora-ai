# Visora AI

**Visora AI** is a laptop-based AI vision dashboard that receives, validates, and analyzes images uploaded from an Android device over local Wi-Fi. It provides a React dashboard for viewing captured frames and AI analysis results, with optional automatic analysis and secure device pairing.

## ⚠️ Important Disclaimers

- **This is a development prototype.** It has **not** been tested on a physical Android device, an emulator, or over a real Wi-Fi network.
- **No real AI vision API calls have been made.** The system uses a mock AI provider by default. Groq and Gemini integration is configured but untested.
- **HTTP is used, not HTTPS.** Data is transmitted unencrypted over the local network. Use only on a trusted local network.
- **Camera operation is not verified on a physical device.** The Android app builds successfully but has not been installed or tested on a Samsung Galaxy M34 5G or any other physical device.
- **No keyboard lighting or concealed answer transmission** is implemented or supported.

---

## Table of Contents

- [Project Overview](#project-overview)
- [Problem It Solves](#problem-it-solves)
- [Key Features](#key-features)
- [Architecture](#architecture)
- [Technology Stack](#technology-stack)
- [Folder Structure](#folder-structure)
- [Backend Setup (Windows)](#backend-setup-windows)
- [Frontend Setup (Windows)](#frontend-setup-windows)
- [Android Setup](#android-setup)
- [Environment Variables](#environment-variables)
- [API Endpoint Reference](#api-endpoint-reference)
- [Android-to-Laptop Wi-Fi Pairing](#android-to-laptop-wi-fi-pairing)
- [Security and Privacy](#security-and-privacy)
- [Testing and Build Instructions](#testing-and-build-instructions)
- [Current Limitations](#current-limitations)
- [Roadmap](#roadmap)
- [Development Notes](#development-notes)

---

## Project Overview

Visora AI is a laptop-based visual understanding assistant. It receives images from an Android camera app over local Wi-Fi, validates them, optionally runs AI vision analysis, and displays results in a React dashboard.

The system consists of three components:

1. **Backend** – FastAPI (Python 3.13) server that receives, validates, stores, and analyzes images.
2. **Frontend** – React 18 + Vite 5 laptop dashboard that displays frames and analysis results.
3. **Android App** – Native Kotlin + CameraX application that captures frames and uploads them over Wi-Fi.

---

## Problem It Solves

Visora AI enables visual data captured by an Android phone's camera to be sent to a laptop over a local Wi-Fi network for analysis and display. The system is designed for local, private, offline-capable visual processing without relying on cloud services for image transport.

## Key Features

| Feature | Status | Notes |
|---------|--------|-------|
| Image upload via FastAPI backend | Implemented | Supports PNG, JPG, JPEG, WEBP; 10 MB max |
| AI vision analysis (mock provider) | Implemented | Mock provider only; Groq/Gemini configured but untested |
| Android camera frame upload | Implemented (untested on device) | Requires device pairing and authentication |
| Background / foreground camera service | Implemented (untested on device) | Runs as a foreground service with persistent notification |
| React laptop dashboard | Implemented | Dashboard with frame preview, analysis results, pairing UI |
| Automatic analysis with rate limiting | Implemented | Off by default; minimum 15-second interval; same-frame deduplication |
| Device pairing and authentication | Implemented | Pairing token + device token model; device tokens can be revoked |
| Image size and type validation | Implemented | 10 MB max; PNG/JPG/JPEG/WEBP accepted |
| In-memory storage | Implemented | Frames and analysis results are lost on backend restart |

### Features NOT Verified

- Physical Android device operation (Samsung Galaxy M34 5G)
- Android emulator operation
- Screen-off camera capture
- Real Groq/Gemini API calls (mock provider only)
- Physical Wi-Fi frame transmission
- Production deployment

---

## Architecture

```mermaid
flowchart TD
    subgraph Android["Android Device (Kotlin + CameraX)"]
        A[Camera Foreground Service] --> B[Frame Capture ~1 FPS]
        B --> C[FrameUploader]
        C --> D[Wi-Fi Network]
        D -->|multipart/form-data| E[Backend API]
    end

    subgraph Laptop["Laptop (FastAPI Backend)"]
        E --> F[Frame Store]
        F --> G[Auto-Analysis Controller]
        G --> H[Vision Provider: Mock/Groq/Gemini]
        H --> I[Analysis History Store]
        F --> J[Dashboard API]
    end

    subgraph Dashboard["React Dashboard (Vite)"]
        J --> K[WebSocket/Polling]
        K --> L[Frames Panel]
        K --> M[Connection Status]
        K --> N[Pairing Status]
        K --> O[Continuous Analysis]
    end

    E -.->|Device Token Auth| K
    style Android fill:#e1f5fe
    style Laptop fill:#e8f5e9
    style Dashboard fill:#fff3e0
```

### Data Flow

1. **Android** captures camera frames (~1 FPS) via CameraX in a foreground service.
2. Frames are uploaded via `multipart/form-data` to `POST /api/frames/upload` with a device token in the `Authorization` header.
3. The **FastAPI backend** validates the image (type, size, openability), stores it in memory, and optionally runs AI analysis.
4. The **React dashboard** polls `GET /api/frames/recent` to display frames and analysis results.
5. **Automatic analysis** runs on the backend at a configurable interval (default 30s, minimum 15s) and only analyzes new frames (never the same frame twice).

---

## Technology Stack

| Component | Technology | Version |
|-----------|------------|---------|
| Backend | FastAPI | 0.115+ |
| Backend Language | Python | 3.13 |
| Backend Server | Uvicorn | 0.34+ |
| Frontend | React | 18.3.1 |
| Frontend Build Tool | Vite | 5.4 |
| Android | Kotlin | — |
| Android SDK | API 36 | — |
| Android minSdk | API 24 | — |
| Camera Library | CameraX | 1.4.0 |
| Image Processing | Pillow | 11+ |
| HTTP Client | httpx | 0.27+ |
| Environment Loading | python-dotenv | 1+ |

---

## Folder Structure

```
visora-ai/
├── backend/
│   ├── app/
│   │   ├── main.py                  # FastAPI application with all endpoints
│   │   └── services/
│   │       ├── vision_service.py    # AI vision provider abstraction (Mock/Groq/Gemini)
│   │       ├── frame_store.py       # In-memory frame storage
│   │       ├── analysis_history.py  # AI analysis result storage
│   │       ├── auto_analysis.py     # Automatic analysis controller
│   │       ├── pairing_store.py     # Pairing and device token store
│   │       └── auth.py              # Device token authentication dependency
│   ├── requirements.txt             # Python dependencies
│   ├── .env.example                 # Environment variable template (not committed)
│   └── .venv/                       # Python virtual environment (not committed)
├── frontend/
│   ├── src/
│   │   ├── App.jsx                  # Main React component
│   │   ├── main.jsx                 # React entry point
│   │   ├── index.css                # Styles
│   │   ├── services/
│   │   │   └── api.js               # API client functions
│   │   └── components/
│   │       ├── UploadArea.jsx       # Drag-and-drop image upload
│   │       ├── ResultPanel.jsx      # Upload result display
│   │       ├── ConnectionStatus.jsx # Backend connection status
│   │       ├── FramesPanel.jsx      # Received frames display
│   │       ├── ContinuousAnalysis.jsx # Automatic analysis UI
│   │       └── PairingStatus.jsx    # Device pairing UI
│   ├── package.json                 # Node dependencies
│   └── vite.config.js               # Vite configuration (port 5173)
├── android/
│   ├── app/
│   │   ├── src/main/
│   │   │   ├── java/com/visora/ai/
│   │   │   │   ├── MainActivity.kt    # Main activity with pairing UI
│   │   │   │   ├── CameraForegroundService.kt  # Camera foreground service
│   │   │   │   ├── FrameUploader.kt   # Frame upload with retries
│   │   │   │   └── CameraHolder.kt    # Shared camera surface holder
│   │   │   ├── res/
│   │   │   └── AndroidManifest.xml  # App manifest with permissions
│   ├── build.gradle.kts             # Gradle build configuration
│   └── settings.gradle.kts          # Gradle settings
├── .gitignore                       # Git ignore rules
├── OpenCodeResults/                 # Milestone reports (not part of app)
└── README.md                        # This file
```

---

## Backend Setup (Windows)

### Prerequisites

- Python 3.13 (verified: Python 3.13.15)
- `pip` (comes with Python)

### Steps

1. **Navigate to the backend directory:**
   ```powershell
   cd backend
   ```

2. **Create a virtual environment:**
   ```powershell
   python -m venv .venv
   ```

3. **Activate the virtual environment:**
   ```powershell
   .\.venv\Scripts\activate
   ```

4. **Install dependencies:**
   ```powershell
   pip install -r requirements.txt
   ```

   This installs: `fastapi`, `uvicorn[standard]`, `python-multipart`, `pillow`, `python-dotenv`, `httpx`.

5. **Configure environment variables:**
   Copy `.env.example` to `.env` and adjust values as needed:
   ```powershell
   copy .env.example .env
   ```
   Edit `.env` to set `APP_NAME`, `HOST`, `PORT`, `AI_VISION_PROVIDER`, and any API keys if using Groq or Gemini.

6. **Start the backend:**
   ```powershell
   uvicorn app.main:app --reload --host 0.0.0.0 --port 8000
   ```

   The server will be available at `http://127.0.0.1:8000`. The API documentation is available at `http://127.0.0.1:8000/docs`.

---

## Frontend Setup (Windows)

### Prerequisites

- Node.js and npm (verified: Node.js v24.20.0, npm 11.19.0)

### Steps

1. **Navigate to the frontend directory:**
   ```powershell
   cd frontend
   ```

2. **Install dependencies:**
   ```powershell
   npm install
   ```

3. **Start the development server:**
   ```powershell
   npm run dev
   ```

   The dashboard will be available at `http://localhost:5173`.

4. **Build for production:**
   ```powershell
   npm run build
   ```

   The built files will be in the `dist/` directory.

---

## Android Setup

### Prerequisites

- Java JDK 17 (verified: Temurin-17.0.21.1)
- Android SDK with:
  - SDK Platform 36 (API 36)
  - Android SDK Build Tools 36.0.0
  - Android SDK Platform Tools 37.0.3
  - Android Emulator 37.3.10 (emulator testing postponed)
- Gradle 8.7 (Gradle wrapper included)
- `ANDROID_HOME` environment variable set to your Android SDK path (e.g., `D:\Tools\AndroidSDK`)

### Steps

1. **Navigate to the Android directory:**
   ```powershell
   cd android
   ```

2. **Build the debug APK:**
   ```powershell
   .\gradlew.bat assembleDebug
   ```

3. **Find the APK:**
   ```
   android/app/build/outputs/apk/debug/app-debug.apk
   ```

### Android Permissions

The app requests the following permissions:
- `CAMERA` – Access the device camera
- `INTERNET` – Send frames to the backend over Wi-Fi
- `FOREGROUND_SERVICE` – Run camera capture as a foreground service
- `FOREGROUND_SERVICE_CAMERA` – Camera access in foreground service (API 34+)
- `POST_NOTIFICATIONS` – Show camera active notification
- `WAKE_LOCK` – Keep CPU awake for capture
- `ACCESS_NETWORK_STATE` – Check network connectivity
- `CREDENTIALS` – Access credentials for device token storage

**Important:** The app does **not** request or use `BOOT_COMPLETED` permission. The camera is **not** activated automatically on boot. Camera operation is explicitly user-controlled via the Start Camera button.

---

## Environment Variables

Create `backend/.env` by copying `backend/.env.example`. The following variables are recognized:

| Variable | Default | Description |
|----------|---------|-------------|
| `APP_NAME` | `Visora AI` | Project name |
| `APP_VERSION` | `0.1.0` | Version string |
| `DEBUG` | `true` | Debug mode (controls CORS origins) |
| `HOST` | `0.0.0.0` | Backend bind host |
| `PORT` | `8000` | Backend bind port |
| `MAX_FILE_SIZE` | `10485760` | Maximum upload size in bytes (10 MB) |
| `AI_VISION_PROVIDER` | `mock` | AI provider: `mock`, `groq`, or `gemini` |
| `AI_VISION_TIMEOUT` | `30` | AI provider request timeout in seconds |
| `GROQ_API_KEY` | (empty) | Groq API key (required if provider=`groq`) |
| `GROQ_VISION_MODEL` | `llama-3.2-11b-vision-preview` | Groq vision model |
| `GEMINI_API_KEY` | (empty) | Gemini API key (required if provider=`gemini`) |
| `GEMINI_VISION_MODEL` | `gemini-1.5-flash` | Gemini vision model |
| `FRAME_STORE_MAX_FRAMES` | `10` | Maximum recent frames to keep in memory |
| `FRAME_STORE_STORE_IMAGES` | `true` | Store base64-encoded image bytes for dashboard display |
| `AI_AUTO_ANALYSIS_ENABLED` | `false` | Enable automatic AI analysis (off by default) |
| `AI_AUTO_ANALYSIS_INTERVAL_SECONDS` | `30` | Interval between automatic analysis attempts |
| `AI_AUTO_ANALYSIS_MIN_INTERVAL_SECONDS` | `15` | Minimum interval between AI calls |
| `AI_ANALYSIS_HISTORY_MAX` | `20` | Maximum analysis results to keep |
| `PAIRING_TOKEN_TTL_MINUTES` | `10` | Pairing token lifetime in minutes |

**Never commit `.env` to Git.** It is listed in `.gitignore`.

---

## API Endpoint Reference

| Endpoint | Method | Auth Required | Description |
|----------|--------|---------------|-------------|
| `GET /` | GET | No | Project name, status, version |
| `GET /health` | GET | No | `{"status":"healthy"}` |
| `GET /docs` | GET | No | Swagger UI documentation |
| `POST /api/capture` | POST | No | Upload image + optional AI analysis (`question` form field) |
| `POST /api/frames/upload` | POST | **Yes** (device token) | Upload camera frame from Android |
| `GET /api/frames/recent` | GET | No | List recent frames (without image data) |
| `GET /api/frames/latest` | GET | No | Get most recent frame (optional `include_image=true`) |
| `GET /api/status` | GET | No | Backend status, frame count, AI provider info |
| `POST /api/frames/analyze` | POST | **Yes** (device token) | Analyze a specific or latest frame |
| `GET /api/frames/analysis/history` | GET | No | Recent analysis results |
| `GET /api/frames/analysis/status` | GET | No | Auto-analysis configuration/status |
| `POST /api/frames/analysis/toggle` | POST | **Yes** (device token) | Enable/disable automatic analysis |
| `POST /api/frames/analysis/interval` | POST | **Yes** (device token) | Set analysis interval (min 15s) |
| `POST /api/pairing/generate` | POST | No | Generate short-lived pairing token |
| `POST /api/pairing/verify` | POST | No | Verify pairing token, create device token |
| `GET /api/pairing/status` | GET | No | Pairing status (no secrets leaked) |
| `GET /api/pairing/devices` | GET | **Yes** (device token) | List paired devices |
| `POST /api/pairing/devices/{device_token}/revoke` | POST | **Yes** (device token) | Revoke a device token |

### Authentication

Two endpoints (`POST /api/frames/upload` and `POST /api/frames/analyze`) require device authentication via the `Authorization: Bearer <device_token>` header. The device token is obtained through the pairing flow described below.

### Image Validation

All image uploads are validated:
- File must have an image content type (`image/png`, `image/jpg`, `image/jpeg`, `image/webp`)
- File size must be ≤ 10 MB
- Image must be openable by Pillow

---

## Android-to-Laptop Wi-Fi Pairing

### Step 1: Start the Backend

Start the FastAPI backend as described in the Backend Setup section. The backend must be running on your laptop and accessible from your Android device over Wi-Fi.

### Step 2: Find Your Laptop's Local IP Address

On your laptop, run:
```powershell
ipconfig
```

Look for your Wi-Fi adapter's IPv4 address (e.g., `192.168.1.50`). **Do not use `127.0.0.1`** – that refers to the phone itself, not the laptop.

### Step 3: Configure the Android Backend URL

1. Open the Visora AI app on your Android device.
2. In the Wi-Fi Upload Settings section, enter your laptop's IP address and port (e.g., `http://192.168.1.50:8000`).
3. Tap **Save Configuration**.

### Step 4: Generate a Pairing Token

On the laptop dashboard, click **Generate Pairing Token**. The backend will create a short-lived pairing token (valid for 10 minutes by default).

### Step 5: Pair the Android Device

1. In the Android app, enter the pairing token from the dashboard.
2. Tap **Pair Device**.
3. The app sends the token to `POST /api/pairing/verify`.
4. If valid, the backend returns a device token.
5. The device token is stored in Android SharedPreferences on the device.
6. The pairing token is single-use and expires after its TTL.

### Step 6: Start Camera Capture

1. Tap **Start Camera** in the Android app.
2. The app starts CameraX and begins capturing frames (~1 FPS).
3. Frames are uploaded to `POST /api/frames/upload` with the device token in the `Authorization: Bearer <token>` header.
4. The laptop dashboard displays received frames in the FramesPanel.

### Step 7: Revoke a Device Token (if needed)

1. In the laptop dashboard, view paired devices.
2. Click **Revoke Device Token** for the device you want to disable.
3. The device token is revoked and can no longer upload frames.

**Important:** Device tokens are stored in Android SharedPreferences. They are **not** committed to Git, not sent in error messages, and not included in URLs. If you suspect a token is compromised, revoke it immediately.

---

## Security and Privacy

### Important Security Notes

1. **HTTP, not HTTPS:** The backend uses plain HTTP. All data, including images and device tokens, is transmitted unencrypted over the local network. **Use only on a trusted local Wi-Fi network.** Do not expose this backend to the public internet.

2. **CORS is not authentication:** CORS controls which browsers can make cross-origin requests, but it does not authenticate clients. All protected endpoints require a valid device token.

3. **No API keys in Android:** The Android app does not contain or transmit any AI provider API keys. AI API keys are read exclusively from backend environment variables.

4. **No secrets in Git:** `.env` files, API keys, device tokens, and pairing tokens are never committed to Git. They are listed in `.gitignore`.

5. **Camera visibility:** The camera runs as a foreground service with a persistent notification that cannot be dismissed. Camera operation is explicitly user-controlled via the Start/Stop buttons. The camera is **not** activated automatically on boot.

6. **Device token security:** Device tokens are stored in Android SharedPreferences. If you suspect a token is compromised, revoke it immediately via the dashboard or the revoke endpoint.

### What Is NOT Protected

- Image data transmitted over Wi-Fi is unencrypted.
- Device tokens stored in SharedPreferences are not encrypted at rest.
- Any device on the same Wi-Fi network that knows the backend URL and has a valid device token can upload frames.

---

## Testing and Build Instructions

### Backend Tests

From the `backend` directory:
```powershell
.\.venv\Scripts\python.exe -c "from app.main import app; print('OK')"
```

### Frontend Production Build

From the `frontend` directory:
```powershell
npm install
npm run build
```

The built files are in `frontend/dist/`.

### Android Debug Build

From the `android` directory:
```powershell
.\gradlew.bat assembleDebug
```

The debug APK is at:
```
android/app/build/outputs/apk/debug/app-debug.apk
```

### What Has Been Tested

- Backend endpoints return correct status codes and responses
- Frontend production build succeeds
- Android debug APK builds successfully
- Image validation (PNG/JPG/JPEG/WEBP, 10 MB max) works
- Pairing token generation and verification works
- Device token revocation works
- Automatic analysis endpoint works with mock AI

### What Has NOT Been Tested

- Physical Samsung Galaxy M34 5G device
- Android emulator
- Real Groq/Gemini API calls (mock provider only)
- Screen-off camera capture
- Physical Wi-Fi frame transmission between Android and laptop

---

## Current Limitations

| Limitation | Severity | Notes |
|------------|----------|-------|
| Physical device testing | High | Not tested on Samsung Galaxy M34 5G |
| Emulator testing | High | Postponed; laptop cannot run emulator reliably |
| Real AI API integration | Medium | Mock provider used; Groq/Gemini untested |
| Screen-off camera | High | Not verified on physical device |
| HTTP (not HTTPS) | Medium | Unencrypted; local network only |
| No authentication on `/api/capture` | Medium | Manual upload endpoint open |
| In-memory storage | Medium | Frames and analysis lost on backend restart |
| Android SharedPreferences security | Low | Device token not encrypted at rest |

---

## Roadmap

1. Physical device testing on Samsung Galaxy M34 5G
2. Real Groq/Gemini API integration and testing
3. User authentication beyond device tokens
4. Persistent storage (database) for frames and analysis
5. HTTPS/TLS support
6. Content-based duplicate detection (beyond frame-ID deduplication)

---

## Development Notes

- All API keys are read exclusively from backend environment variables (`backend/.env`). They are never exposed to the frontend, Android app, logs, or Git.
- The `.env` file is listed in `.gitignore` and must never be committed.
- The Android app does not contain or transmit any AI provider API keys.
- Image data is stored in memory only and is lost when the backend restarts.
- Frame uploads use `multipart/form-data` with the field name `file`.
- AI analysis is opt-in for frame uploads (`analyze` form field, default `false`).
- Automatic analysis runs on the backend at a configurable interval and only analyzes new frames (never the same frame twice).
- Frame uploads continue independently while AI analysis is in progress.
- Polling endpoints (`GET /api/frames/recent`, `GET /api/frames/latest`, `GET /api/status`) never trigger AI calls.

---

## License

No license file exists in this repository. No license is granted. Do not assume any rights to use, modify, or distribute this software beyond what is explicitly granted in writing.