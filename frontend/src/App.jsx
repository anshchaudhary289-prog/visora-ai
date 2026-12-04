import React, { useState } from 'react'
import { uploadImage } from './services/api'
import UploadArea from './components/UploadArea.jsx'
import ResultPanel from './components/ResultPanel.jsx'

export default function App() {
  const [image, setImage] = useState(null)
  const [imagePreview, setImagePreview] = useState(null)
  const [result, setResult] = useState(null)
  const [error, setError] = useState(null)
  const [uploading, setUploading] = useState(false)

  const MAX_FILE_SIZE = 10 * 1024 * 1024 // 10 MB
  const ACCEPTED_TYPES = ['image/png', 'image/jpg', 'image/jpeg', 'image/webp']

  const handleFileSelect = (file) => {
    // Client-side validation: file type
    if (!ACCEPTED_TYPES.includes(file.type)) {
      setError('Unsupported file type. Please upload a PNG, JPG, JPEG, or WEBP image.')
      return
    }

    // Client-side validation: file size
    if (file.size > MAX_FILE_SIZE) {
      setError('File too large. Please choose an image smaller than 10 MB.')
      return
    }

    setError(null)
    setImage(file)
    setImagePreview(URL.createObjectURL(file))
  }

  const removeImage = () => {
    if (imagePreview) {
      URL.revokeObjectURL(imagePreview)
    }
    setImage(null)
    setImagePreview(null)
    setResult(null)
    setError(null)
  }

  const handleUpload = async (e) => {
    e.preventDefault()
    if (!image) return

    setError(null)
    setResult(null)
    setUploading(true)

    try {
      const response = await uploadImage(image)
      setResult(response)
    } catch (err) {
      setError(err.message || 'An unexpected error occurred while uploading.')
    } finally {
      setUploading(false)
    }
  }

  const handleReset = () => {
    removeImage()
    setResult(null)
    setError(null)
  }

  return (
    <div className="app">
      <header className="header">
        <div className="brand-icon">V</div>
        <div className="brand-text">
          <h1>Visora AI</h1>
          <p>Laptop Dashboard &bull; Image Upload</p>
        </div>
      </header>

      <div className="dashboard">
        <UploadArea
          previewSrc={imagePreview}
          removeImage={removeImage}
          onFileSelect={handleFileSelect}
        />

        <ResultPanel result={result} error={error} onReset={handleReset} />
      </div>

      {(!result && !error) && (
        <section className="card empty-state">
          <p>
            Upload an image to send it to the Visora AI backend for validation
            and AI vision analysis.
          </p>
        </section>
      )}

      <div className="actions" style={{ marginTop: '2rem', justifyContent: 'center' }}>
        <button
          type="button"
          className="primary-btn"
          onClick={handleUpload}
          disabled={uploading || !image}
        >
          {uploading ? (
            <>
              <span className="spinner" style={{ marginRight: '0.5rem' }}></span>
              Uploading…
            </>
          ) : (
            'Analyze / Upload'
          )}
        </button>
      </div>

      <footer className="footer">
        Visora AI &middot; Backend: FastAPI &middot; Frontend: React + Vite
      </footer>
    </div>
  )
}
