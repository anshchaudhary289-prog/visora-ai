import React, { useState, useEffect } from 'react'

/**
 * ContinuousAnalysis — controls and displays automatic AI vision analysis.
 *
 * Features:
 * - ON/OFF toggle (OFF by default)
 * - Analyze Now button (on-demand analysis of latest frame)
 * - Configurable analysis interval (min 15s)
 * - Latest analysis result
 * - Recent analysis history
 * - Analysis timestamp, provider, model
 * - Loading, skipped, offline, and error states
 * - Clear indication when Mock AI is being used
 */
export default function ContinuousAnalysis({ pollInterval = 5000 }) {
  const [status, setStatus] = useState(null)
  const [history, setHistory] = useState([])
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState(null)
  const [analyzeNowLoading, setAnalyzeNowLoading] = useState(false)
  const [isMock, setIsMock] = useState(false)

  // Fetch analysis status and history
  useEffect(() => {
    let cancelled = false

    const refresh = async () => {
      if (cancelled) return
      try {
        const [statusData, historyData] = await Promise.all([
          fetch(
            `${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/frames/analysis/status`
          ).then((r) => r.json()),
          fetch(
            `${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/frames/analysis/history?limit=10`
          ).then((r) => r.json()),
        ])
        if (!cancelled) setStatus(statusData)
        if (!cancelled) setHistory(historyData.results ?? [])
        if (!cancelled) setError(null)
        if (!cancelled) setIsMock(statusData?.provider === 'mock' || statusData?.ai_provider === 'mock')
      } catch (err) {
        if (!cancelled) setError(err.message || 'Failed to load analysis status')
      }
    }

    refresh()
    const timer = setInterval(refresh, pollInterval)

    return () => {
      cancelled = true
      clearInterval(timer)
    }
  }, [pollInterval])

  const handleToggle = async (enabled) => {
    setError(null)
    try {
      const data = await fetch(
        `${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/frames/analysis/toggle`,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ enabled }),
        }
      )
      if (!data.ok) throw new Error('Failed to toggle auto-analysis')
      const result = await data.json()
      setStatus((prev) => (prev ? { ...prev, enabled: result.enabled } : prev))
    } catch (err) {
      setError(err.message || 'Failed to toggle auto-analysis')
    }
  }

  const handleSetInterval = async (seconds) => {
    setError(null)
    try {
      const data = await fetch(
        `${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/frames/analysis/interval`,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ seconds }),
        }
      )
      if (!data.ok) throw new Error('Failed to set analysis interval')
      const result = await data.json()
      setStatus((prev) => (prev ? { ...prev, interval_seconds: result.interval_seconds } : prev))
    } catch (err) {
      setError(err.message || 'Failed to set analysis interval')
    }
  }

  const handleAnalyzeNow = async () => {
    setAnalyzeNowLoading(true)
    setError(null)
    try {
      const data = await fetch(
        `${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/frames/analyze`,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ frame_id: null }),
        }
      )
      if (!data.ok) throw new Error('Analysis request failed')
      const result = await data.json()
      // Refresh history to show the new result
      const histData = await fetch(
        `${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/frames/analysis/history?limit=10`
      ).then((r) => r.json())
      setHistory(histData.results ?? [])
      setError(result.error || null)
    } catch (err) {
      setError(err.message || 'Analyze now failed')
    } finally {
      setAnalyzeNowLoading(false)
    }
  }

  const latestAnalysis = history.length > 0 ? history[0] : null

  if (error) {
    return (
      <section className="card">
        <h2>Continuous AI Analysis</h2>
        <div className="error-message">{error}</div>
      </section>
    )
  }

  if (!status) {
    return (
      <section className="card">
        <h2>Continuous AI Analysis</h2>
        <div style={{ color: 'var(--text-muted)' }}>Loading analysis status…</div>
      </section>
    )
  }

  const isEnabled = status.enabled === true
  const intervalSeconds = status.interval_seconds ?? 30
  const isAnalyzing = status.is_analyzing === true
  const lastAnalyzedFrameId = status.last_analyzed_frame_id

  return (
    <section className="card">
      <h2>Continuous AI Analysis</h2>

      {/* Control panel */}
      <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem', marginBottom: '1rem' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
          <label style={{ fontWeight: '600', color: 'var(--text)', margin: 0 }}>
            Automatic Analysis
          </label>
          <button
            type="button"
            className={
              isEnabled
                ? 'primary-btn'
                : 'secondary-btn'
            }
            onClick={() => handleToggle(!isEnabled)}
            disabled={isAnalyzing}
            style={{ padding: '0.5rem 1rem', fontSize: '0.9rem' }}
          >
            {isEnabled ? 'ON' : 'OFF'}
          </button>
          {isMock && (
            <span style={{ fontSize: '0.75rem', color: 'var(--text-muted)', fontStyle: 'italic' }}>
              (mock AI)
            </span>
          )}
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
          <label style={{ fontWeight: '600', color: 'var(--text)', margin: 0 }}>
            Interval (seconds)
          </label>
          <input
            type="number"
            min="15"
            value={intervalSeconds}
            onChange={(e) => {
              const v = parseInt(e.target.value, 10)
              if (!isNaN(v) && v >= 15) {
                handleSetInterval(v)
              }
            }}
            style={{
              padding: '0.5rem',
              fontSize: '0.9rem',
              width: '80px',
              background: 'var(--surface-hover)',
              border: '1px solid var(--border)',
              color: 'var(--text)',
              borderRadius: '6px',
            }}
          />
          <span style={{ fontSize: '0.75rem', color: 'var(--text-muted)' }}>
            minimum 15s
          </span>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
          <button
            type="button"
            className="primary-btn"
            onClick={handleAnalyzeNow}
            disabled={isAnalyzing || analyzeNowLoading}
            style={{ padding: '0.625rem 1.25rem', fontSize: '0.95rem' }}
          >
            {analyzeNowLoading ? (
              <>
                <span className="spinner" style={{ marginRight: '0.5rem' }}></span>
                Analyzing…
              </>
            ) : (
              'Analyze Now'
            )}
          </button>
          {isAnalyzing && (
            <span style={{ fontSize: '0.75rem', color: 'var(--text-muted)' }}>
              Analysis in progress…
            </span>
          )}
        </div>
      </div>

      {/* Status summary */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(140px, 1fr))', gap: '1rem', marginBottom: '1rem' }}>
        <div className="result-item">
          <span className="label">Auto Analysis</span>
          <span className="value" style={{ color: isEnabled ? 'var(--success)' : 'var(--text-muted)' }}>
            {isEnabled ? 'Enabled' : 'Disabled'}
          </span>
        </div>
        <div className="result-item">
          <span className="label">Interval</span>
          <span className="value">{intervalSeconds}s</span>
        </div>
        <div className="result-item">
          <span className="label">Status</span>
          <span className="value">
            {isAnalyzing ? 'Analyzing…' : isEnabled ? 'Idle' : 'Disabled'}
          </span>
        </div>
        <div className="result-item">
          <span className="label">Provider</span>
          <span className="value">
            {status.ai_provider ?? status.provider ?? 'mock'}
          </span>
        </div>
      </div>

      {/* Latest analysis result */}
      <div style={{ marginBottom: '1rem' }}>
        <h3 style={{ margin: 0, fontSize: '1rem', color: 'var(--text)' }}>Latest Analysis</h3>
        {latestAnalysis ? (
          <div className="result-grid" style={{ marginTop: '0.5rem' }}>
            <div className="result-item">
              <span className="label">Frame #{latestAnalysis.frame_id}</span>
              <span className="value">{latestAnalysis.frame_filename}</span>
            </div>
            <div className="result-item">
              <span className="label">Provider</span>
              <span className="value">
                {latestAnalysis.provider}
                {latestAnalysis.provider === 'mock' ? ' (mock)' : ''}
              </span>
            </div>
            <div className="result-item">
              <span className="label">Model</span>
              <span className="value">{latestAnalysis.model ?? '—'}</span>
            </div>
            <div className="result-item">
              <span className="label">Result</span>
              <span className="value" style={{ color: latestAnalysis.success ? 'var(--success)' : 'var(--error)' }}>
                {latestAnalysis.success ? 'Success' : 'Failed'}
              </span>
            </div>
            <div className="result-item" style={{ gridColumn: '1 / -1' }}>
              <span className="label">Analysis</span>
              <span className="value" style={{ whiteSpace: 'pre-wrap', fontSize: '0.9rem' }}>
                {latestAnalysis.analysis ?? latestAnalysis.error ?? 'No analysis text'}
              </span>
            </div>
            <div className="result-item" style={{ gridColumn: '1 / -1' }}>
              <span className="label">Time</span>
              <span className="value">
                {latestAnalysis.timestamp ? new Date(latestAnalysis.timestamp).toLocaleString() : '—'}
              </span>
            </div>
          </div>
        ) : (
          <div style={{ color: 'var(--text-muted)', fontSize: '0.9rem' }}>
            No analysis results yet. Click "Analyze Now" or enable automatic analysis.
          </div>
        )}
      </div>

      {/* Recent history */}
      <div style={{ marginBottom: '1rem' }}>
        <h3 style={{ margin: 0, fontSize: '1rem', color: 'var(--text)' }}>Recent Analysis History</h3>
        {history.length === 0 ? (
          <div style={{ color: 'var(--text-muted)', fontSize: '0.9rem' }}>
            No analysis history yet.
          </div>
        ) : (
          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
            {history.map((h) => (
              <div
                key={h.id}
                className="result-item"
                style={{
                  background: 'var(--surface-hover)',
                  border: '1px solid var(--border)',
                  borderRadius: '8px',
                  padding: '0.75rem',
                  fontSize: '0.9rem',
                }}
              >
                <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.25rem' }}>
                  <span className="label">Frame #{h.frame_id}</span>
                  <span className="value" style={{ fontSize: '0.85rem' }}>
                    {new Date(h.timestamp).toLocaleTimeString()}
                  </span>
                </div>
                <div style={{ color: 'var(--text-muted)', fontSize: '0.85rem' }}>
                  {h.provider}{h.provider === 'mock' ? ' (mock)' : ''} &bull;
                  {h.model ?? 'unknown model'} &bull;
                  {h.success ? 'Success' : 'Failed'}
                </div>
                <div
                  style={{
                    marginTop: '0.25rem',
                    fontSize: '0.85rem',
                    whiteSpace: 'pre-wrap',
                    color: 'var(--text)',
                  }}
                >
                  {h.analysis ?? h.error ?? 'No analysis text'}
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Info note */}
      <div style={{ marginTop: '1rem', padding: '0.75rem', background: 'rgba(99, 102, 241, 0.08)', border: '1px solid rgba(99, 102, 241, 0.3)', borderRadius: '8px', fontSize: '0.8rem', color: 'var(--text-muted)' }}>
        <strong>How it works:</strong> Automatic analysis runs on the backend at the
        configured interval. It only analyzes new frames (never the same frame twice)
        and never runs more than one analysis at a time. Frame uploads continue
        independently while analysis is in progress. Polling endpoints never
        trigger AI calls.
      </div>
    </section>
  )
}
