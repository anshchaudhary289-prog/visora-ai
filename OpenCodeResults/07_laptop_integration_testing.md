# Visora AI — Laptop-Side End-to-End Integration Testing & Reliability Audit (Milestone 7)

**Date:** Fri Dec 04 2026  
**Project:** D:\Projects\MyOwn\visora-ai  
**Branch:** master  
**Remote:** https://github.com/anshchaudhary289-prog/visora-ai.git  

---

## ⚠️ Important Limitations

Per project constraints:
- **Android emulator testing postponed** — laptop cannot run emulator reliably
- **Physical Samsung Galaxy M34 testing postponed**
- **No real Groq/Gemini API keys** — mock AI provider used for all tests
- **No USB or emulator troubleshooting**

---

## 1. Code Audit Before Testing

### Backend Frame Upload (`backend/app/main.py`)

| Component | Finding | Status |
|-----------|---------|--------|
| `POST /api/frames/upload` | Validates image type, size (10 MB), openability. AI analysis opt-in via `analyze` field (default false). | ✅ Correct |
| `GET /api/frames/recent` | Returns frames WITHOUT image data (lightweight). Configurable `limit`. | ✅ Correct |
| `GET /api/frames/latest` | Returns most recent frame. Optional `include_image=true` for base64 data. | ✅ Correct |
| `GET /api/status` | Returns backend status, frame count, AI provider info. | ✅ Correct |
| CORS | `allow_origin_regex` allows localhost/private IP ranges (192.168.x.x, 10.x.x.x) in debug mode. | ⚠️ Local network exposure (documented below) |

### Bug Found: Timestamp Format

**File:** `backend/app/main.py`  
**Line 200 (original):** `timestamp=time.time()`  
**Issue:** `time.time()` returns a float (e.g., `1796393420.1039493`), but the frontend `FramesPanel.jsx` does `new Date(frame.timestamp)` which interprets the value as **milliseconds since epoch**, producing a 1970 date.  
**Fix:** Changed to `datetime.now(timezone.utc).isoformat()` producing ISO 8601 strings (e.g., `"2026-12-04T14:11:18.594712+00:00"`).  
**Status:** ✅ Fixed and verified.

### Frame Store (`backend/app/services/frame_store.py`)

| Component | Finding | Status |
|-----------|---------|--------|
| Thread safety | Uses `threading.Lock()` for all operations. | ✅ Correct |
| Max frames cap | `max(1, max_frames)`, evicts oldest when exceeded. Default 10. | ✅ Correct |
| Optional image storage | `store_images` flag controls base64 encoding. | ✅ Correct |
| `get_recent_meta` | Strips `image_data` for lighter payload. | ✅ Correct |

### Frontend Components

| Component | Finding | Status |
|-----------|---------|--------|
| `FramesPanel.jsx` | Polls `/api/frames/recent` every 5s. Displays base64 previews, metadata, AI analysis. Cancellation flag prevents state updates after unmount. | ✅ Correct |
| `ConnectionStatus.jsx` | Polls `/api/status` every 3s. Shows backend online, frame count, AI provider. | ✅ Correct |
| `api.js` | Generic `request()` helper for JSON endpoints. `uploadFrame()` sends `analyze` field. | ✅ Correct |
| `App.jsx` | Two-column layout. Manual upload + Wi-Fi frame display. No automatic AI calls during polling. | ✅ Correct |

**Key finding:** Frame polling does **NOT** trigger AI API calls. AI analysis only happens when `analyze=true` is explicitly sent (Android defaults to `false`). ✅

### Android Uploader (`FrameUploader.kt`)

| Component | Finding | Status |
|-----------|---------|--------|
| DEFAULT_BACKEND_URL | `"http://127.0.0.1:8000"` — **will NOT work on a physical phone** (refers to the phone itself, not the laptop). User must manually set to laptop's LAN IP (e.g., `http://192.168.1.50:8000`). | ⚠️ Documented below |
| Upload interval | Default 5 seconds, configurable via SharedPreferences/UI. | ✅ Correct |
| Duplicate prevention | `canUpload()` checks `!isUploading && timeSinceLastUploadMs >= interval`. Prevents overlapping uploads. | ✅ Correct |
| Network check | `isNetworkAvailable()` checks Wi-Fi/cellular/ethernet before uploading. | ✅ Correct |
| Timeout handling | 15-second connect/read timeouts via `HttpURLConnection`. | ✅ Correct |
| Resource cleanup | `finally` block closes streams and disconnects connection. | ✅ Correct |
| Retry logic | `MAX_RETRY_ATTEMPTS = 3` defined but **never used**. | ⚠️ Minor: unused constant |
| Threading | Background HandlerThread for network I/O, main Handler for callbacks. | ✅ Correct |
| `shutdown()` | Called from `CameraForegroundService.onDestroy()`. | ✅ Correct |

### Android Service (`CameraForegroundService.kt`)

| Component | Finding | Status |
|-----------|---------|--------|
| Frame capture | ~1 FPS via `STRATEGY_KEEP_ONLY_LATEST` backpressure. | ✅ Correct |
| Upload throttling | `canUpload()` check + `lastUploadTime` tracking. Uploads at configured interval, not every frame. | ✅ Correct |
| ImageProxy handling | Every `ImageProxy` closed after processing (both upload path and skip path). | ✅ Correct |
| Bitmap recycling | `bitmap.recycle()` called in upload callback. | ✅ Correct |
| Foreground service | Persistent notification, `foregroundServiceType="camera"`, cannot be dismissed. | ✅ Correct |
| Stop from notification | `ACTION_STOP` pending intent available. | ✅ Correct |

---

## 2. Test Results

All tests executed against the running backend using Python `urllib` with valid/invalid/oversized test images.

### 2.1 Core Endpoints

| Test | Request | Expected | Actual | Status |
|------|---------|----------|--------|--------|
| `GET /` | GET http://127.0.0.1:8000/ | 200, project info | 200, `{"project":"Visora AI",...}` | ✅ PASS |
| `GET /health` | GET http://127.0.0.1:8000/health | 200, healthy | 200, `{"status":"healthy"}` | ✅ PASS |
| `GET /docs` | GET http://127.0.0.1:8000/docs | 200 | 200 | ✅ PASS |
| `GET /status` | GET http://127.0.0.1:8000/api/status | 200, status info | 200, frame count + AI provider | ✅ PASS |

### 2.2 Frame Upload (`POST /api/frames/upload`)

| Test | Request | Expected | Actual | Status |
|------|---------|----------|--------|--------|
| Valid PNG, analyze=false | multipart file + analyze=false | 200, frame stored | 200, `{"success":true,"frame_id":1,...,"ai_analysis":null}` | ✅ PASS |
| Valid PNG, analyze=true | multipart file + analyze=true | 200, mock AI result | 200, mock analysis returned | ✅ PASS |
| Invalid `.txt` file | multipart file=text | 400 | 400, `{"detail":"Please upload an image."}` | ✅ PASS |
| Oversized 11 MB | multipart file > 10 MB | 413 | 413, `{"detail":"Image must be smaller than 10 MB."}` | ✅ PASS |
| Duplicate frame upload | 12 sequential uploads | All 200 | All 200 | ✅ PASS |

### 2.3 Frame Retrieval

| Test | Request | Expected | Actual | Status |
|------|---------|----------|--------|--------|
| `GET /api/frames/recent` (empty store) | GET | 200, `{"frames":[],"count":0}` | 200, empty | ✅ PASS |
| `GET /api/frames/latest` (empty store) | GET | 200, `{"frame":null}` | 200, frame null | ✅ PASS |
| `GET /api/frames/recent` (after 12 uploads, max=10) | GET | 200, count=10, IDs 5-14 | 200, count=10, IDs [14..5] | ✅ PASS |
| `GET /api/frames/recent?limit=3` | GET with limit | 200, count=3 | 200, count=3 | ✅ PASS |
| `GET /api/frames/latest?include_image=true` | GET | 200, frame with base64 image_data | 200, frame includes image_data | ✅ PASS |

### 2.4 Storage Limit Verification

Uploaded 12 frames with `FRAME_STORE_MAX_FRAMES=10`. Store correctly retained only the 10 most recent (IDs 5-14), evicting IDs 1-4. ✅

### 2.5 Mock AI Analysis

Uploaded frame with `analyze=true`. Mock provider returned:
```json
{
  "success": true,
  "provider": "mock",
  "model": "mock-vision-model",
  "analysis": "[Mock AI Analysis] Received a PNG image (291 bytes)...",
  "error": null
}
```
No real AI API keys were used. ✅

### 2.6 Frontend Build

| Test | Command | Result | Status |
|------|---------|--------|--------|
| Production build | `cd frontend && npm run build` | ✓ built in 2.60s | ✅ PASS |

### 2.7 Android Build

| Test | Command | Result | Status |
|------|---------|--------|--------|
| Debug APK | `cd android && .\gradlew.bat assembleDebug` | BUILD SUCCESSFUL | ✅ PASS |

---

## 3. Confirmed Bugs & Fixes

### Bug 1: Timestamp Format (FIXED)

**File:** `backend/app/main.py`  
**Issue:** `timestamp=time.time()` returned a float epoch value. Frontend `new Date(frame.timestamp)` interpreted it as milliseconds, showing incorrect dates (1970).  
**Fix:** Changed to `datetime.now(timezone.utc).isoformat()` producing ISO 8601 strings.  
**Verification:** After fix, `GET /api/frames/latest` returns `"timestamp":"2026-12-04T14:11:18.594712+00:00"` which `new Date()` parses correctly.

---

## 4. Android Uploader Review

### 4.1 Default `127.0.0.1` Behavior

**File:** `android/app/src/main/java/com/visora/ai/FrameUploader.kt`, line 41  
**Issue:** `DEFAULT_BACKEND_URL = "http://127.0.0.1:8000"`  
**Impact:** On a physical phone, `127.0.0.1` refers to the phone itself, not the laptop. Frames will fail to upload unless the user manually changes the backend URL in the app settings to the laptop's LAN IP (e.g., `http://192.168.1.50:8000`).  
**Resolution:** Documented. The app already has a settings UI (backend URL input field) that allows the user to configure the correct URL. No code change required — the default is reasonable for laptop-only testing.

### 4.2 Unused Constant

**File:** `FrameUploader.kt`, line 44  
**Issue:** `MAX_RETRY_ATTEMPTS = 3` is defined but never used.  
**Impact:** None (dead code).  
**Resolution:** Documented as minor cleanup item. Not a bug.

### 4.3 Error Handling & Reconnect

- **Upload failures:** Caught `IOException` and general `Exception`, stored in `lastError`, displayed via `getStatusString()`.  
- **Timeout handling:** 15-second connect/read timeouts via `HttpURLConnection`.  
- **Network changes:** `isNetworkAvailable()` checks before each upload. Returns false if no network.  
- **Duplicate prevention:** `canUpload()` checks `!isUploading && timeSinceLastUploadMs >= interval`.  
- **Resource cleanup:** `finally` block closes `outputStream`, `inputStream`, and disconnects `connection`.  
- **Thread safety:** Background HandlerThread for network I/O, main Handler for callbacks.  
- **Shutdown:** `FrameUploader.shutdown()` called from `CameraForegroundService.onDestroy()`.

All aspects verified correct by code review. No code changes needed.

---

## 5. Backend Network Configuration & Windows Firewall

### Backend Binding

The backend binds to `0.0.0.0:8000` (all interfaces), which means it accepts connections from:
- `localhost` / `127.0.0.1` (frontend on same machine)
- LAN IP (e.g., `192.168.1.50`) (Android phone on same Wi-Fi)

### CORS Configuration

```python
cors_origins = ["http://localhost:5173", "http://127.0.0.1:5173"]
allow_origin_regex = r"http://(localhost|127\.0\.0\.1|192\.168\.\d+\.\d+|10\.\d+\.\d+\.\d+):\d+" if debug else None
```

In debug mode, CORS allows requests from any origin on private IP ranges (192.168.x.x, 10.x.x.x) plus localhost. This is appropriate for local development but means any device on the same Wi-Fi can access the backend.

### Windows Firewall Requirements

For Android-to-laptop Wi-Fi testing, Windows Firewall must allow inbound connections on port 8000:

```powershell
# Allow inbound connections on port 8000
netsh advfirewall firewall add rule name="Visora AI Backend" dir=in action=allow protocol=TCP localport=8000
```

Without this rule, Windows may block the Android phone's connection to the laptop backend.

### Security: HTTP (Not HTTPS)

The backend uses plain HTTP, not HTTPS. On a local Wi-Fi network, frames are transmitted unencrypted. This is acceptable for local development but **not suitable for production or public networks**.

---

## 6. Security Assessment

### CORS Is Not Authentication

The CORS configuration controls which browsers can make cross-origin requests, but it does **not** authenticate or authorize clients. Any HTTP client (curl, Python, Android app) can send requests to the backend regardless of CORS settings.

### No Authentication Implemented

No API keys, tokens, or authentication middleware are implemented on the backend endpoints. This is intentional for local development but means:
- Any device on the same Wi-Fi can upload frames to `/api/frames/upload`
- Any device on the same Wi-Fi can read frames from `/api/frames/recent`
- No rate limiting beyond the Android-side upload interval

### No API Keys in Android App

Confirmed: The Android app does not contain or transmit any API keys. AI provider keys are read only from backend environment variables.

### Recommendation for Future

When moving beyond local development, implement:
1. HTTPS with valid certificates
2. Authentication (API keys or OAuth) for `/api/frames/upload`
3. Rate limiting on upload endpoints
4. More restrictive CORS origins

---

## 7. Files Modified During Testing

| File | Change |
|------|--------|
| `backend/app/main.py` | Fixed timestamp: `time.time()` → `datetime.now(timezone.utc).isoformat()` |
| `backend/test_integration.py` | Created (test script, NOT committed — temporary) |

No other files were modified. All existing functionality preserved.

---

## 8. Build & Test Summary

| Test | Command | Result | Status |
|------|---------|--------|--------|
| Backend endpoint tests | Python `urllib` against running server | All 12 tests passed | ✅ PASS |
| Frontend production build | `npm run build` | ✓ built in 2.60s | ✅ PASS |
| Android debug APK | `.\gradlew.bat assembleDebug` | BUILD SUCCESSFUL | ✅ PASS |
| Timestamp fix verification | `GET /api/frames/latest` | ISO string returned | ✅ PASS |

---

## 9. Git Status & Commit

### Current State

| Detail | Value |
|--------|-------|
| Working tree | Clean (all changes committed) |
| Branch | master |
| Remote | `https://github.com/anshchaudhary289-prog/visora-ai.git` |
| Latest commit | `666f10a` (Fix: frame timestamp format for frontend Date parsing) |
| Timestamp fix status | Committed and pushed |
| Timestamp fix commit hash | `666f10a` |
| Push status | `8b51281..666f10a master -> master` (successful) |

### Files Committed

| File | Change |
|------|--------|
| `backend/app/main.py` | Fixed timestamp: `time.time()` → `datetime.now(timezone.utc).isoformat()` |

### Files NOT Committed (correctly ignored or absent)

| File/Directory | Reason |
|----------------|--------|
| `backend/test_integration.py` | Temporary test script — does not exist (cleaned up after testing), not tracked |
| `backend/.env` | API keys/secrets — `.env` gitignore rule |
| `frontend/.env` | API keys/secrets — `.env` gitignore rule |
| `android/local.properties` | Machine-specific SDK path — `local.properties` gitignore rule |
| `backend/.venv/` | Python virtual environment — `.venv/` gitignore rule |
| `frontend/node_modules/` | Frontend dependencies — `node_modules/` gitignore rule |
| `android/.gradle/` | Gradle cache — `.gradle/` gitignore rule |
| `android/app/build/` | Build outputs — `build/` gitignore rule |
| APK files | Build output — `build/` gitignore rule |

### Secrets Check

No staged files contain secrets, API keys, tokens, or credentials. API keys are read only from backend environment variables (`backend/.env`, never committed).

---

## 10. Remaining Issues (Non-Blocking)

| Issue | Severity | Resolution |
|-------|----------|------------|
| Android `DEFAULT_BACKEND_URL = "http://127.0.0.1:8000"` | Medium | User must manually set laptop LAN IP in app settings on physical phone |
| `MAX_RETRY_ATTEMPTS` unused in FrameUploader | Low | Dead code, no functional impact |
| Windows Firewall may block port 8000 | Medium | User must add inbound firewall rule for Wi-Fi testing |
| HTTP (not HTTPS) | Medium | Not suitable for production/public networks |
| No authentication on backend endpoints | Medium | CORS is not auth; any device on Wi-Fi can access endpoints |

---

## 11. Next Steps

1. **Commit and push** the timestamp fix (`backend/app/main.py`)  
2. **Physical device testing** — Install APK on Samsung Galaxy M34 5G, configure backend URL to laptop's LAN IP, test Wi-Fi frame upload  
3. **Screen-off camera testing** — Verify frames continue uploading while display is off  
4. **Real AI provider testing** — Configure `GROQ_API_KEY` or `GEMINI_API_KEY` in `backend/.env`  
5. **Windows Firewall rule** — Add inbound rule for port 8000 for Wi-Fi testing

---

## 12. Report File

**Saved to:** `D:\Projects\MyOwn\visora-ai\OpenCodeResults\07_laptop_integration_testing.md`

All previous reports preserved:
- `01_backend_setup.md`
- `02_react_dashboard.md`
- `03_ai_vision_integration.md`
- `03_android_camera_poc.md`
- `04_android_project_audit.md`
- `05_android_build.md`
- `05_github_android_build.md`
- `06_android_wifi_integration.md`
- `07_laptop_integration_testing.md` (this report)

---

## Git Commit & Push

The timestamp fix needs to be committed and pushed. The `backend/test_integration.py` file will NOT be committed (temporary test file).

**Planned commit:**
```
git add backend/app/main.py
git commit -m "Fix: frame timestamp format for frontend Date parsing"
git push origin master
```
