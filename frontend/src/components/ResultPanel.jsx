import React from 'react'

/**
 * ResultPanel — displays backend response including AI vision analysis.
 */
export default function ResultPanel({ result, error, onReset }) {
  if (error) {
    return (
      <section className="card">
        <h2>Upload Result</h2>
        <div className="error-message">{error}</div>
        <button
          type="button"
          className="reset-btn"
          onClick={onReset}
        >
          Try again
        </button>
      </section>
    )
  }

  if (!result) {
    return null
  }

  const ai = result.ai_analysis || {}
  const aiSuccess = ai.success === true
  const aiError = ai.error || null

  return (
    <section className={`card result-panel result-success`}>
      <h2>Upload Complete</h2>
      <div className="result-grid">
        <div className="result-item">
          <span className="label">Filename</span>
          <span className="value">{result.filename}</span>
        </div>
        <div className="result-item">
          <span className="label">Image size</span>
          <span className="value">
            {(result.image_size / 1024).toFixed(2)} KB
          </span>
        </div>
        <div className="result-item">
          <span className="label">Format</span>
          <span className="value">
            {result.image_format ? result.image_format.toUpperCase() : '—'}
          </span>
        </div>
        <div className="result-item" style={{ gridColumn: '1 / -1' }}>
          <span className="label">Status</span>
          <span className="value" style={{ color: 'var(--success)' }}>
            &#10003; {result.success ? 'Success' : 'Received'}
          </span>
        </div>
        <div className="result-item" style={{ gridColumn: '1 / -1' }}>
          <span className="label">Message</span>
          <span className="value">{result.message}</span>
        </div>
      </div>

      {/* AI Analysis Section */}
      <section className="card" style={{ marginTop: '1.5rem' }}>
        <h2 style={{ marginTop: 0 }}>AI Vision Analysis</h2>
        {aiError ? (
          <div className="error-message">
            AI analysis unavailable: {aiError}
          </div>
        ) : aiSuccess && ai.analysis ? (
          <>
            <div className="result-item">
              <span className="label">Provider</span>
              <span className="value">
                {ai.provider} ({ai.model || '—'})
              </span>
            </div>
            <div className="result-item" style={{ gridColumn: '1 / -1' }}>
              <span className="label">Analysis</span>
              <span className="value" style={{ whiteSpace: 'pre-wrap' }}>
                {ai.analysis}
              </span>
            </div>
          </>
        ) : (
          <div className="error-message">
            AI analysis was not performed. No provider is configured.
          </div>
        )}
      </section>

      <button
        type="button"
        className="reset-btn"
        onClick={onReset}
      >
        Upload another image
      </button>
    </section>
  )
}
