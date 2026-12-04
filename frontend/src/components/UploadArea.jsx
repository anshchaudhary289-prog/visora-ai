import React from 'react'

/**
 * UploadArea — drag & drop zone with browse button and image preview.
 * Props:
 *   previewSrc   - object URL of the selected image (to display preview)
 *   onFileSelect - called with the selected File
 *   removeImage  - called to clear the current selection
 */
export default function UploadArea({ previewSrc, onFileSelect, removeImage }) {
  const [dragOver, setDragOver] = React.useState(false)
  const fileInputRef = React.useRef(null)

  const handleDragOver = (e) => {
    e.preventDefault()
    setDragOver(true)
  }

  const handleDragLeave = (e) => {
    e.preventDefault()
    setDragOver(false)
  }

  const handleDrop = (e) => {
    e.preventDefault()
    setDragOver(false)
    const file = e.dataTransfer.files[0]
    if (file) onFileSelect(file)
  }

  const handleFileInput = (e) => {
    const file = e.target.files[0]
    if (file) onFileSelect(file)
  }

  const accept = '.png,.jpg,.jpeg,.webp'

  return (
    <section className="card">
      <h2>Upload Image</h2>

      {previewSrc ? (
        <div className="image-preview-wrapper">
          <div className="image-preview">
            <img src={previewSrc} alt="Preview" />
            <button
              type="button"
              className="remove-btn"
              onClick={removeImage}
              aria-label="Remove image"
            >
              &times;
            </button>
          </div>
          <div className="file-info">
            <p>Image selected. Change or remove it, then upload.</p>
          </div>
        </div>
      ) : (
        <div
          className={`upload-area ${dragOver ? 'drag-over' : ''}`}
          onDragOver={handleDragOver}
          onDragLeave={handleDragLeave}
          onDrop={handleDrop}
          onClick={() => fileInputRef.current.click()}
        >
          <div className="upload-icon">&#128247;</div>
          <p>
            Drag and drop an image here, or click to browse.
          </p>
          <button
            type="button"
            className="browse-btn"
            onClick={() => fileInputRef.current.click()}
          >
            Browse files
          </button>
          <input
            ref={fileInputRef}
            type="file"
            accept={accept}
            onChange={handleFileInput}
            aria-label="Select image file"
          />
          <p style={{ fontSize: '0.8rem', marginTop: '0.75rem', color: 'var(--text-muted)' }}>
            Supported: PNG, JPG, JPEG, WEBP &bull; Max 10 MB
          </p>
        </div>
      )}
    </section>
  )
}
