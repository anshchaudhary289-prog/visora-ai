from fastapi import FastAPI, UploadFile, File, HTTPException, Form
from fastapi.middleware.cors import CORSMiddleware
from PIL import Image
from io import BytesIO
import os

from dotenv import load_dotenv
from app.services.vision_service import get_vision_provider

# Load environment variables from backend/.env (never committed to Git)
load_dotenv()

app = FastAPI(
    title="Visora AI",
    description="AI-powered visual understanding assistant",
    version="0.1.0",
)

# CORS configuration for frontend development (Vite dev server)
app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://localhost:5173", "http://127.0.0.1:5173"],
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
