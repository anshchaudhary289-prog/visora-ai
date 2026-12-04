import React, { useState, useEffect } from 'react'

/**
 * FramesPanel — displays recent camera frames uploaded via Wi-Fi from Android.
 * Shows frame metadata, base64 image preview, and AI analysis results.
 * Polls the backend periodically for new frames.
 */
export default function FramesPanel({ pollInterval = 5000 }) {
  const [frames, setFrames] = useState([])
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState(null)

  useEffect(() => {
    let cancelled = false

    const fetchFrames = async () => {
      if (cancelled) return
      setLoading(true)
      try {
        const data = await fetch(
          `${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/frames/recent?limit=10`
        )
          .then((r) => r.json())
        if (!cancelled) setFrames(data.frames ?? [])
        if (!cancelled) setError(null)
      } catch (err) {
        if (!cancelled) setError(err.message || 'Failed to load frames')
      } finally {
        if (!cancelled) setLoading(false)
      }
      if (!cancelled) {
        setTimeout(fetchFrames, pollInterval)
      }
    }

    fetchFrames()

    return () => {
      cancelled = true
    }
  }, [pollInterval])

  if (error) {
    return (
      <section className="card">
        <h2>Recent Frames</h2>
        <div className="error-message">{error}</div>
      </section>
    )
  }

  if (loading && frames.length === 0) {
    return (
      <section className="card">
        <h2>Recent Frames</h2>
        <div style={{ color: 'var(--text-muted)' }}>Loading frames…</div>
      </section>
    )
  }

  if (frames.length === 0) {
    return (
      <section className="card">
        <h2>Recent Frames</h2>
        <div style={{ color: 'var(--text-muted)' }}>
          No frames uploaded yet. Start the camera on your Android device and
          ensure it is on the same Wi-Fi network as this laptop.
        </div>
      </section>
    )
  }

  return (
    <section className="card">
      <h2>Recent Frames</h2>
      <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
        {frames.map((frame) => (
          <div
            key={frame.id}
            className="frame-card"
            style={{
              background: 'var(--surface-hover)',
              border: '1px solid var(--border)',
              borderRadius: '10px',
              padding: '1rem',
            }}
          >
            <div style={{ display: 'flex', gap: '1rem', alignItems: 'flex-start' }}>
              {frame.image_data ? (
                <img
                  src={`data:image/${frame.image_format};base64,${frame.image_data}`}
                  alt="Frame preview"
                  style={{
                    width: '120px',
                    height: '90px',
                    objectFit: 'cover',
                    borderRadius: '8px',
                    border: '1px solid var(--border)',
                  }}
                />
              ) : (
                <div
                  style={{
                    width: '120px',
                    height: '90px',
                    background: 'var(--surface)',
                    border: '1px dashed var(--border)',
                    borderRadius: '8px',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    color: 'var(--text-muted)',
                    fontSize: '0.8rem',
                  }}
                >
                  No preview
                </div>
              )}
              <div style={{ flex: 1 }}>
                <div style={{ fontWeight: '600', marginBottom: '0.25rem' }}>
                  {frame.filename}
                </div>
                <div className="result-item" style={{ marginBottom: '0.25rem' }}>
                  <span className="label">Size</span>
                  <span className="value">
                    {(frame.image_size / 1024).toFixed(2)} KB
                  </span>
                </div>
                <div className="result-item" style={{ marginBottom: '0.25rem' }}>
                  <span className="label">Format</span>
                  <span className="value">
                    {frame.image_format?.toUpperCase() ?? '—'}
                  </span>
                </div>
                <div className="result-item" style={{ marginBottom: '0.25rem' }}>
                  <span className="label">Time</span>
                  <span className="value">
                    {frame.timestamp ? new Date(frame.timestamp).toLocaleTimeString() : '—'}
                  </span>
                </div>
              </div>
            </div>

            {/* AI Analysis */}
            {frame.analysis?.analysis ? (
              <div
                style={{
                  marginTop: '0.75rem',
                  padding: '0.75rem',
                  background: 'rgba(34, 197, 94, 0.08)',
                  border: '1px solid rgba(34, 197, 94, 0.3)',
                  borderRadius: '8px',
                }}
              >
                <div style={{ fontWeight: '600', color: 'var(--success)', marginBottom: '0.25rem' }}>
                  AI Analysis ({frame.analysis.provider ?? 'unknown'})
                </div>
                <div
                  style={{
                    whiteSpace: 'pre-wrap',
                    fontSize: '0.9rem',
                    color: 'var(--text)',
                  }}
                >
                  {frame.analysis.analysis}
                </div>
              </div>
            ) : frame.analysis?.error ? (
              <div
                style={{
                  marginTop: '0.75rem',
                  padding: '0.75rem',
                  background: 'rgba(239, 68, 68, 0.08)',
                  border: '1px solid rgba(239, 68, 68, 0.3)',
                  borderRadius: '8px',
                }}
              >
                <div style={{ fontWeight: '600', color: 'var(--error)', marginBottom: '0.25rem' }}>
                  AI Analysis
                </div>
                <div style={{ fontSize: '0.9rem', color: 'var(--text-muted)' }}>
                  {frame.analysis.error}
                </div>
              </div>
            ) : null}
          </div>
        ))}
      </div>
    </section>
  )
}
