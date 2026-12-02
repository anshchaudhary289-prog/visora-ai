
from fastapi import FastAPI, UploadFile, File, HTTPException
from PIL import Image
from io import BytesIO

app = FastAPI(
    title="Visora AI",
    description="AI-powered visual understanding assistant",
    version="0.1.0"
)


@app.get("/")
async def root():
    return {
        "project": "Visora AI",
        "status": "running",
        "version": "0.1.0"
    }


@app.get("/health")
async def health():
    return {"status": "healthy"}


@app.post("/api/capture")
async def capture_image(file: UploadFile = File(...)):
    if not file.content_type or not file.content_type.startswith("image/"):
        raise HTTPException(
            status_code=400,
            detail="Please upload an image."
        )

    contents = await file.read()

    if len(contents) > 10 * 1024 * 1024:
        raise HTTPException(
            status_code=413,
            detail="Image must be smaller than 10 MB."
        )

    try:
        image = Image.open(BytesIO(contents))
        image.verify()
    except Exception:
        raise HTTPException(
            status_code=400,
            detail="Invalid or unsupported image."
        )

    return {
        "success": True,
        "filename": file.filename,
        "image_size": len(contents),
        "message": "Image received successfully. AI processing will be added next."
    }
