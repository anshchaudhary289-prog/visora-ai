from fastapi import FastAPI, UploadFile, File, HTTPException, Form, Body, Depends
from fastapi import status as fastapi_status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.security import HTTPBearer
from PIL import Image
from io import BytesIO
import os
import base64
import threading
from datetime import datetime, timezone
from typing import Optional

from dotenv import load_dotenv
from app.services.vision_service import get_vision_provider
from app.services.frame_store import FrameStore
from app.services.analysis_history import AnalysisHistoryStore
from app.services.auto_analysis import AutoAnalysisController
from app.services.pairing_store import PairingStore
from app.services.auth import init_auth, get_current_device

# Load environment variables from backend/.env (never committed to Git)
load_dotenv()

app = FastAPI(
    title="Visora AI",
    description="AI-powered visual understanding assistant",
    version="0.1.0",
)

# In-memory frame store for Wi-Fi uploads from Android
frame_store = FrameStore(
    max_frames=int(os.getenv("FRAME_STORE_MAX_FRAMES", "10")),
    store_images=os.getenv("FRAME_STORE_STORE_IMAGES", "true").lower() == "true",
)

# In-memory analysis history store
analysis_history = AnalysisHistoryStore(
    max_results=int(os.getenv("AI_ANALYSIS_HISTORY_MAX", "20")),
)

# Pairing and device token store for secure Android-to-laptop communication
pairing_store = PairingStore(
    pairing_token_ttl_minutes=int(os.getenv("PAIRING_TOKEN_TTL_MINUTES", "10")),
)

# Initialize auth module with pairing store
init_auth(pairing_store)

# Automatic AI analysis controller
auto_analysis = AutoAnalysisController(
    frame_store=frame_store,
    analysis_store=analysis_history,
    default_interval=int(os.getenv("AI_AUTO_ANALYSIS_INTERVAL_SECONDS", "30")),
    min_interval=int(os.getenv("AI_AUTO_ANALYSIS_MIN_INTERVAL_SECONDS", "15")),
)

# Background auto-analysis thread control
_auto_analysis_stop = threading.Event()
_auto_analysis_thread: Optional[threading.Thread] = None

# CORS configuration for frontend development (Vite dev server) and Android
# In debug mode, allow all origins so the Android app on the same Wi-Fi can
# reach the laptop backend. In production, restrict to known origins.
debug = os.getenv("DEBUG", "true").lower() == "true"
cors_origins = ["http://localhost:5173", "http://127.0.0.1:5173"]

app.add_middleware(
    CORSMiddleware,
    allow_origins=cors_origins,
    allow_origin_regex=r"http://(localhost|127\.0\.0\.1|192\.168\.\d+\.\d+|10\.\d+\.\d+\.\d+):\d+" if debug else None,
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


async def _analyze_frame_by_id(frame_id: int) -> dict:
    """
    Analyze a stored frame by ID using the configured vision provider.

    Retrieves the frame (including base64 image data) from the frame store,
    runs AI analysis, stores the result in the analysis history, and updates
    the frame's analysis result in the frame store.

    Returns the analysis result dict.
    """
    frame = frame_store.get_latest() if frame_id is None else None
    if frame_id is not None:
        # Find the specific frame by scanning recent frames
        all_frames = frame_store.get_recent(limit=frame_store.get_count())
        frame = next((f for f in all_frames if f["id"] == frame_id), None)

    if frame is None:
        return {
            "success": False,
            "provider": "unknown",
            "model": None,
            "analysis": None,
            "error": f"Frame {frame_id} not found",
            "frame_id": frame_id,
        }

    image_bytes = None
    if frame.get("image_data"):
        try:
            image_bytes = base64.b64decode(frame["image_data"])
        except Exception:
            image_bytes = None

    if image_bytes is None:
        return {
            "success": False,
            "provider": "unknown",
            "model": None,
            "analysis": None,
            "error": "Frame image data not available",
            "frame_id": frame["id"],
        }

    image_format = frame.get("image_format", "png")
    provider = get_vision_provider()

    try:
        analysis_result = await provider.analyze_image(
            image_bytes=image_bytes,
            image_format=image_format,
            question="Describe this image in detail.",
        )
    except Exception as exc:
        analysis_result = {
            "success": False,
            "provider": getattr(provider, "__class__", type("Unknown", (), {"__name__": "unknown"})).__name__,
            "model": getattr(provider, "model", None),
            "analysis": None,
            "error": f"Provider error: {str(exc)}",
        }

    # Store in analysis history
    stored = analysis_history.add_result(
        frame_id=frame["id"],
        frame_filename=frame.get("filename", "unknown"),
        provider=analysis_result.get("provider", "unknown"),
        model=analysis_result.get("model"),
        analysis=analysis_result.get("analysis"),
        error=analysis_result.get("error"),
    )

    # Update the frame's stored analysis result
    try:
        # Rebuild frame list to find and update the specific frame
        all_frames = frame_store.get_recent(limit=frame_store.get_count())
        for f in all_frames:
            if f["id"] == frame["id"]:
                f["analysis"] = analysis_result
                break
    except Exception:
        pass

    return {
        "success": analysis_result.get("success", False),
        "provider": analysis_result.get("provider", "unknown"),
        "model": analysis_result.get("model"),
        "analysis": analysis_result.get("analysis"),
        "error": analysis_result.get("error"),
        "frame_id": frame["id"],
        "frame_filename": frame.get("filename", "unknown"),
    }


def _auto_analysis_loop() -> None:
    """Background loop for automatic AI analysis of stored frames."""

    def analyze_fn(frame_id: int) -> dict:
        return _analyze_frame_by_id(frame_id)

    auto_analysis.run_loop(
        analyze_fn=analyze_fn,
        poll_interval=5.0,
        stop_event=_auto_analysis_stop,
    )


@app.on_event("startup")
def _startup() -> None:
    """Start the background auto-analysis thread on app startup."""
    global _auto_analysis_thread
    _auto_analysis_thread = threading.Thread(
        target=_auto_analysis_loop,
        daemon=True,
        name="visora-auto-analysis",
    )
    _auto_analysis_thread.start()


@app.on_event("shutdown")
def _shutdown() -> None:
    """Signal the background auto-analysis thread to stop."""
    _auto_analysis_stop.set()
    if _auto_analysis_thread is not None:
        _auto_analysis_thread.join(timeout=5.0)


@app.get("/")
async def root():
    return {
        "project": "Visora AI",
        "status": "running",
        "version": "0.1.0",
    }


@app.get("/health")
async def health():
    return {"status": "healthy"}


@app.post("/api/capture")
async def capture_image(
    file: UploadFile = File(...),
    question: str = Form(None),
):
    """Receive and validate an uploaded image, then run AI vision analysis.

    Validation (unchanged):
      - File must be an image (content-type starts with "image/")
      - File size must be <= 10 MB
      - Image must be openable by Pillow

    After validation, the image is sent to the configured AI vision provider
    (Groq, Gemini, or mock for development). The provider is selected via the
    AI_VISION_PROVIDER environment variable. API keys are read only from
    backend environment variables.
    """
    # --- Existing image validation (unchanged) ---
    if not file.content_type or not file.content_type.startswith("image/"):
        raise HTTPException(
            status_code=400,
            detail="Please upload an image.",
        )

    contents = await file.read()

    if len(contents) > 10 * 1024 * 1024:
        raise HTTPException(
            status_code=413,
            detail="Image must be smaller than 10 MB.",
        )

    try:
        image = Image.open(BytesIO(contents))
        image.verify()
        # Re-open after verify() because verify() can leave the file in an
        # unusable state; we only need the format here.
        image = Image.open(BytesIO(contents))
        image_format = (image.format or "PNG").lower()
    except Exception:
        raise HTTPException(
            status_code=400,
            detail="Invalid or unsupported image.",
        )

    # --- AI vision analysis (new) ---
    provider = get_vision_provider()
    analysis_result = await provider.analyze_image(
        image_bytes=contents,
        image_format=image_format,
        question=question,
    )

    # Build response. Upload success is reported independently of AI analysis
    # so that a missing/misconfigured AI key never breaks image receipt.
    response = {
        "success": True,
        "filename": file.filename,
        "image_size": len(contents),
        "image_format": image_format,
        "message": "Image received successfully.",
        "ai_analysis": analysis_result,
    }

    if not analysis_result.get("success"):
        response["message"] += (
            f" AI analysis skipped: {analysis_result.get('error', 'unknown error')}"
        )

    return response


@app.post("/api/frames/upload")
async def upload_frame(
    file: UploadFile = File(...),
    analyze: str = Form("false"),
    current_device: dict = Depends(get_current_device),
):
    """Receive a camera frame from Android via Wi-Fi.

    Requires device authentication via Authorization: Bearer <device_token>.

    This endpoint is optimized for frequent frame uploads from an Android
    camera service. Unlike POST /api/capture, AI analysis is opt-in via the
    `analyze` form field so that every frame does not trigger an expensive
    AI request.

    Validation (same as /api/capture):
      - File must be an image (content-type starts with "image/")
      - File size must be <= 10 MB
      - Image must be openable by Pillow

    The frame is stored in the in-memory frame store so the laptop dashboard
    can poll for recent frames and display them.
    """
    # --- Image validation (same as /api/capture) ---
    if not file.content_type or not file.content_type.startswith("image/"):
        raise HTTPException(
            status_code=400,
            detail="Please upload an image.",
        )

    contents = await file.read()

    if len(contents) > 10 * 1024 * 1024:
        raise HTTPException(
            status_code=413,
            detail="Image must be smaller than 10 MB.",
        )

    try:
        image = Image.open(BytesIO(contents))
        image.verify()
        image = Image.open(BytesIO(contents))
        image_format = (image.format or "PNG").lower()
    except Exception:
        raise HTTPException(
            status_code=400,
            detail="Invalid or unsupported image.",
        )

    # --- Optional AI analysis (opt-in, default: false) ---
    should_analyze = analyze.lower() == "true"
    analysis_result = {
        "success": False,
        "provider": "skipped",
        "model": None,
        "analysis": None,
        "error": "AI analysis not requested for this frame.",
    }

    if should_analyze:
        provider = get_vision_provider()
        analysis_result = await provider.analyze_image(
            image_bytes=contents,
            image_format=image_format,
            question=None,
        )

    # --- Store frame (transport only; analysis stored separately) ---
    frame = frame_store.add_frame(
        filename=file.filename or "unknown",
        image_size=len(contents),
        image_format=image_format,
        analysis_result=analysis_result,
        image_bytes=contents,
        timestamp=datetime.now(timezone.utc).isoformat(),
    )

    return {
        "success": True,
        "frame_id": frame["id"],
        "filename": file.filename,
        "image_size": len(contents),
        "image_format": image_format,
        "message": "Frame received via Wi-Fi.",
        "device_id": current_device["device_id"],
        "ai_analysis": analysis_result if should_analyze else None,
    }


@app.get("/api/frames/recent")
async def get_recent_frames(limit: int = 20):
    """Return the most recent frames uploaded via Wi-Fi.

    Returns frames WITHOUT image data for a lighter payload. Use
    GET /api/frames/latest?include_image=true for the latest frame with
    image data if needed.
    """
    frames = frame_store.get_recent_meta(limit=limit)
    return {"frames": frames, "count": len(frames)}


@app.get("/api/frames/latest")
async def get_latest_frame(include_image: bool = False):
    """Return the most recent frame uploaded via Wi-Fi.

    Set include_image=true to get the base64-encoded image data.
    """
    if include_image:
        frame = frame_store.get_latest()
    else:
        frame = frame_store.get_latest_meta()

    if frame is None:
        return {"frame": None, "message": "No frames uploaded yet."}

    return {"frame": frame}


@app.get("/api/status")
async def status():
    """Return backend and Wi-Fi connection status."""
    return {
        "status": "running",
        "project": "Visora AI",
        "version": "0.1.0",
        "frame_store_count": frame_store.get_count(),
        "ai_provider": get_vision_provider().__class__.__name__,
        "ai_configured": get_vision_provider().is_configured(),
        "auto_analysis": auto_analysis.get_status(),
    }


@app.post("/api/frames/analyze")
async def analyze_frame(
    frame_id: Optional[int] = Body(None, embed=True),
    current_device: dict = Depends(get_current_device),
):
    """
    Analyze a specific stored frame or the latest unanalyzed frame.

    Requires device authentication via Authorization: Bearer <device_token>.

    Body: {"frame_id": <int>} or {"frame_id": null} for latest unanalyzed.

    This is a manual/on-demand analysis endpoint. It does not trigger
    automatic analysis. Returns the analysis result.
    """
    latest_frame = frame_store.get_latest_meta()
    latest_frame_id = latest_frame.get("id") if latest_frame else None

    if frame_id is not None:
        # Analyze the specific requested frame
        result = await _analyze_frame_by_id(frame_id)
        auto_analysis.mark_done(frame_id)
        return result

    # No specific frame ID: analyze the latest unanalyzed frame
    if latest_frame_id is None:
        return {
            "success": False,
            "provider": "unknown",
            "model": None,
            "analysis": None,
            "error": "No frames available to analyze",
            "frame_id": None,
        }

    result = await _analyze_frame_by_id(latest_frame_id)
    auto_analysis.mark_done(latest_frame_id)
    return result


@app.get("/api/frames/analysis/history")
async def get_analysis_history(limit: int = 20):
    """Return recent AI analysis results."""
    results = analysis_history.get_recent(limit=limit)
    return {"results": results, "count": len(results)}


@app.get("/api/frames/analysis/status")
async def get_analysis_status():
    """Return automatic analysis configuration and status."""
    return auto_analysis.get_status()


@app.post("/api/frames/analysis/toggle")
async def toggle_auto_analysis(enabled: bool = Body(..., embed=True)):
    """Enable or disable automatic AI analysis."""
    auto_analysis.set_enabled(enabled)
    return {"enabled": auto_analysis.enabled, "message": f"Auto-analysis {'enabled' if enabled else 'disabled'}"}


@app.post("/api/frames/analysis/interval")
async def set_analysis_interval(seconds: int = Body(..., embed=True)):
    """Set the automatic analysis interval in seconds (min 15)."""
    auto_analysis.set_interval(seconds)
    return {
        "interval_seconds": auto_analysis.interval_seconds,
        "min_interval_seconds": 15,
        "message": f"Analysis interval set to {auto_analysis.interval_seconds} seconds",
    }


# ============================================================================
# Pairing and Device Token Management
# ============================================================================

@app.post("/api/pairing/generate")
async def generate_pairing_token(
    ttl_minutes: int = Body(10, embed=True),
):
    """
    Generate a new pairing token for Android device registration.

    This endpoint is publicly accessible (no authentication required) so that
    the laptop dashboard can generate a pairing token for the Android app to use.

    Returns a short-lived pairing token that can be used by an Android app
    to pair with this backend.

    The token expires after ttl_minutes (default 10) and can only be used once.
    """
    token = pairing_store.generate_pairing_token(ttl_minutes=ttl_minutes)
    return {
        "pairing_token": token,
        "expires_in_minutes": ttl_minutes,
        "message": "Pairing token generated. Enter this on your Android device to pair.",
        "warning": "Do not share this token. It allows device pairing.",
    }


@app.post("/api/pairing/verify")
async def verify_pairing_token(
    pairing_token: str = Body(..., embed=True),
    device_name: str = Body("Android Device", embed=True),
):
    """
    Verify a pairing token and create a device token.

    This endpoint is called by the Android app after receiving a pairing
    token from the laptop dashboard. On success, returns a device token
    that should be stored securely on the Android device and sent with
    all subsequent upload/analyze requests.

    The pairing token is single-use and expires after its TTL.
    """
    entry = pairing_store.validate_pairing_token(pairing_token)
    if entry is None:
        raise HTTPException(
            status_code=fastapi_status.HTTP_400_BAD_REQUEST,
            detail="Invalid or expired pairing token.",
        )

    # Consume the pairing token (associate with a new device ID)
    if not pairing_store.consume_pairing_token(pairing_token, pairing_store.get_device_count() + 1):
        raise HTTPException(
            status_code=fastapi_status.HTTP_400_BAD_REQUEST,
            detail="Pairing token already used or expired.",
        )

    # Generate device token
    device_token = pairing_store.generate_device_token(device_name=device_name)

    return {
        "device_token": device_token,
        "device_name": device_name,
        "message": "Pairing successful. Store this device token securely on your Android device.",
        "warning": "Do not share this token. It grants access to upload frames.",
    }


@app.get("/api/pairing/status")
async def get_pairing_status():
    """
    Get pairing status without revealing any tokens.

    Safe to call from unauthenticated clients. Returns whether pairing
    is available and how many devices are registered.
    """
    return {
        "pairing_available": True,
        "paired_devices": pairing_store.get_device_count(),
        "message": "Pairing endpoint is available.",
    }


@app.get("/api/pairing/devices")
async def list_paired_devices(
    current_device: dict = Depends(get_current_device),
):
    """List all registered devices. Requires device authentication."""
    return {
        "devices": pairing_store.get_device_list(),
        "count": pairing_store.get_device_count(),
    }


@app.post("/api/pairing/devices/{device_token}/revoke")
async def revoke_device_token(
    device_token: str,
    current_device: dict = Depends(get_current_device),
):
    """Revoke a device token, preventing further uploads from that device."""
    if not pairing_store.revoke_device_token(device_token):
        raise HTTPException(
            status_code=fastapi_status.HTTP_400_BAD_REQUEST,
            detail="Device token not found or already revoked.",
        )
    return {"message": "Device token revoked successfully."}
