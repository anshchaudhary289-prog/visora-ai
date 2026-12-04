from fastapi import FastAPI, UploadFile, File, HTTPException, Form
from fastapi.middleware.cors import CORSMiddleware
from PIL import Image
from io import BytesIO
import os
from datetime import datetime, timezone

from dotenv import load_dotenv
from app.services.vision_service import get_vision_provider
from app.services.frame_store import FrameStore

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
):
    """Receive a camera frame from Android via Wi-Fi.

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
    }
