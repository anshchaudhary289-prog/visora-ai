import React from 'react'

/**
 * ConnectionStatus — shows backend connectivity and upload status.
 * Polls the backend /api/status endpoint periodically.
 */
export default function ConnectionStatus({ pollInterval = 3000 }) {
  const [status, setStatus] = React.useState(null)
  const [error, setError] = React.useState(null)
  const [polling, setPolling] = React.useState(true)

  React.useEffect(() => {
    let cancelled = false

    const fetchStatus = async () => {
      if (!polling) return
      try {
        const data = await fetch(`${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/status`)
          .then((r) => r.json())
        if (!cancelled) setStatus(data)
        if (!cancelled) setError(null)
      } catch (err) {
        if (!cancelled) setError(err.message || 'Backend unreachable')
        if (!cancelled) setStatus(null)
      }
      if (!cancelled && polling) {
        setTimeout(fetchStatus, pollInterval)
      }
    }

    fetchStatus()

    return () => {
      cancelled = true
    }
  }, [pollInterval])

  React.useEffect(() => {
    setPolling(true)
  }, [pollInterval])

  if (!polling) {
    return null
  }

  if (error) {
    return (
      <section className="card">
        <h2>Connection</h2>
        <div className="error-message">{error}</div>
      </section>
    )
  }

  if (!status) {
    return (
      <section className="card">
        <h2>Connection</h2>
        <div style={{ color: 'var(--text-muted)' }}>Connecting…</div>
      </section>
    )
  }

  const aiConfigured = status.ai_configured === true
  const aiProvider = status.ai_provider || 'unknown'

  return (
    <section className="card">
      <h2>Connection</h2>
      <div className="result-grid">
        <div className="result-item">
          <span className="label">Backend</span>
          <span className="value" style={{ color: 'var(--success)' }}>
            &#10003; Online
          </span>
        </div>
        <div className="result-item">
          <span className="label">Frames Stored</span>
          <span className="value">{status.frame_store_count ?? 0}</span>
        </div>
        <div className="result-item">
          <span className="label">AI Provider</span>
          <span className="value">
            {aiProvider} ({aiConfigured ? 'configured' : 'mock only'})
          </span>
        </div>
      </div>
    </section>
  )
}
