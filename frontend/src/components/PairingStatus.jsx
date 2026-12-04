import React, { useState, useEffect } from 'react'

/**
 * PairingStatus — displays pairing status and provides pairing controls.
 *
 * Features:
 * - Pairing status display (paired/not paired)
 * - Pairing token generation (from backend)
 * - Pair device form (enter pairing token from dashboard)
 * - Revoke device token
 * - Test connection to backend
 * - Clear indication of mock vs real mode
 */
export default function PairingStatus({ pollInterval = 5000 }) {
  const [paired, setPaired] = useState(false)
  const [deviceName, setDeviceName] = useState('')
  const [pairingToken, setPairingToken] = useState('')
  const [pairingInput, setPairingInput] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState(null)
  const [backendUrl, setBackendUrl] = useState('http://127.0.0.1:8000')

  // Fetch pairing status from backend
  useEffect(() => {
    let cancelled = false

    const refresh = async () => {
      if (cancelled) return
      try {
        const data = await fetch(
          `${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/pairing/status`
        )
          .then((r) => r.json())
        if (!cancelled) {
          setPaired(data.paired_devices > 0)
          setError(null)
        }
      } catch (err) {
        if (!cancelled) setError(err.message || 'Backend unreachable')
      }
    }

    refresh()
    const timer = setInterval(refresh, pollInterval)

    return () => {
      cancelled = true
      clearInterval(timer)
    }
  }, [pollInterval])

  const handleGenerateToken = async () => {
    setLoading(true)
    setError(null)
    try {
      const data = await fetch(
        `${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/pairing/generate`,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
        }
      )
      if (!data.ok) throw new Error('Failed to generate pairing token')
      const result = await data.json()
      setPairingToken(result.pairing_token)
      setError(null)
    } catch (err) {
      setError(err.message || 'Failed to generate pairing token')
    } finally {
      setLoading(false)
    }
  }

  const handlePairDevice = async () => {
    setLoading(true)
    setError(null)
    try {
      const data = await fetch(
        `${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/pairing/verify`,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            pairing_token: pairingInput,
            device_name: 'Android Device',
          }),
        }
      )
      if (!data.ok) throw new Error('Pairing failed')
      const result = await data.json()
      setPaired(true)
      setDeviceName(result.device_name)
      setPairingInput('')
      setError(null)
    } catch (err) {
      setError(err.message || 'Pairing failed')
    } finally {
      setLoading(false)
    }
  }

  const handleRevokeToken = async () => {
    setLoading(true)
    setError(null)
    try {
      await fetch(
        `${import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'}/api/pairing/devices/${encodeURIComponent(pairingInput)}/revoke`,
        {
          method: 'POST',
        }
      )
      setPaired(false)
      setDeviceName('')
      setPairingInput('')
      setError(null)
    } catch (err) {
      setError(err.message || 'Failed to revoke device token')
    } finally {
      setLoading(false)
    }
  }

  const handleTestConnection = async () => {
    setLoading(true)
    setError(null)
    try {
      const data = await fetch(
        `${backendUrl}/api/status`
      )
      if (!data.ok) throw new Error(`Backend returned ${data.status}`)
      const result = await data.json()
      setError(null)
    } catch (err) {
      setError(err.message || 'Backend unreachable')
    } finally {
      setLoading(false)
    }
  }

  return (
    <section className="card">
      <h2>Device Pairing</h2>

      {/* Pairing Status */}
      <div style={{ marginBottom: '1rem' }}>
        <h3 style={{ margin: 0, fontSize: '1rem', color: 'var(--text)' }}>Pairing Status</h3>
        <div className="result-item">
          <span className="label">Status</span>
          <span className="value" style={{ color: paired ? 'var(--success)' : 'var(--text-muted)' }}>
            {paired ? 'Paired' : 'Not Paired'}
          </span>
        </div>
        {deviceName && (
          <div className="result-item">
            <span className="label">Device</span>
            <span className="value">{deviceName}</span>
          </div>
        )}
      </div>

      {/* Pairing Token Generation */}
      <div style={{ marginBottom: '1rem' }}>
        <h3 style={{ margin: 0, fontSize: '1rem', color: 'var(--text)' }}>Generate Pairing Token</h3>
        <div style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
          {pairingToken ? (
            <>
              <div style={{ background: 'var(--surface-hover)', border: '1px solid var(--border)', borderRadius: '8px', padding: '1rem' }}>
                <span style={{ fontWeight: '600', fontSize: '0.9rem', color: 'var(--text)' }}>{pairingToken}</span>
                <span style={{ fontSize: '0.75rem', color: 'var(--text-muted)', marginLeft: '0.5rem' }}>Copy this to your Android app</span>
              </div>
              <button
                type="button"
                className="secondary-btn"
                onClick={handleGenerateToken}
                disabled={loading}
                style={{ padding: '0.625rem 1.25rem', fontSize: '0.95rem' }}
              >
                {loading ? 'Generating...' : 'Generate New Token'}
              </button>
            </>
          ) : (
            <button
              type="button"
              className="primary-btn"
              onClick={handleGenerateToken}
              disabled={loading}
              style={{ padding: '0.625rem 1.25rem', fontSize: '0.95rem' }}
            >
              {loading ? 'Generating...' : 'Generate Pairing Token'}
            </button>
          )}
        </div>
      </div>

      {/* Device Pairing Form */}
      <div style={{ marginBottom: '1rem' }}>
        <h3 style={{ margin: 0, fontSize: '1rem', color: 'var(--text)' }}>Pair Android Device</h3>
        <div style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
          <input
            type="text"
            placeholder="Enter pairing token from dashboard"
            value={pairingInput}
            onChange={(e) => setPairingInput(e.target.value)}
            style={{
              padding: '0.75rem',
              fontSize: '0.9rem',
              flex: 1,
              background: 'var(--surface-hover)',
              border: '1px solid var(--border)',
              color: 'var(--text)',
              borderRadius: '6px',
            }}
          />
          <button
            type="button"
            className="primary-btn"
            onClick={handlePairDevice}
            disabled={loading || !pairingInput.trim()}
            style={{ padding: '0.625rem 1.25rem', fontSize: '0.95rem' }}
          >
            {loading ? 'Pairing...' : 'Pair Device'}
          </button>
        </div>
      </div>

      {/* Revoke Device Token */}
      {paired && (
        <div style={{ marginBottom: '1rem' }}>
          <h3 style={{ margin: 0, fontSize: '1rem', color: 'var(--text)' }}>Revoke Device</h3>
          <button
            type="button"
            className="secondary-btn"
            onClick={handleRevokeToken}
            disabled={loading}
            style={{ padding: '0.625rem 1.25rem', fontSize: '0.95rem', color: 'var(--error)' }}
          >
            {loading ? 'Revoking...' : 'Revoke Device Token'}
          </button>
        </div>
      )}

      {/* Backend Connection Test */}
      <div style={{ marginBottom: '1rem' }}>
        <h3 style={{ margin: 0, fontSize: '1rem', color: 'var(--text)' }}>Test Backend Connection</h3>
        <div style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
          <input
            type="text"
            placeholder="Backend URL (e.g. http://192.168.1.50:8000)"
            value={backendUrl}
            onChange={(e) => setBackendUrl(e.target.value)}
            style={{
              padding: '0.75rem',
              fontSize: '0.9rem',
              background: 'var(--surface-hover)',
              border: '1px solid var(--border)',
              color: 'var(--text)',
              borderRadius: '6px',
            }}
          />
          <button
            type="button"
            className="secondary-btn"
            onClick={handleTestConnection}
            disabled={loading}
            style={{ padding: '0.625rem 1.25rem', fontSize: '0.95rem' }}
          >
            {loading ? 'Testing...' : 'Test Connection'}
          </button>
        </div>
      </div>

      {/* Error Message */}
      {error && (
        <div className="error-message">{error}</div>
      )}

      {/* Info Note */}
      <div style={{ marginTop: '1rem', padding: '0.75rem', background: 'rgba(99, 102, 241, 0.08)', border: '1px solid rgba(99, 102, 241, 0.3)', borderRadius: '8px', fontSize: '0.8rem', color: 'var(--text-muted)' }}>
        <strong>How pairing works:</strong>
        <ol style={{ marginTop: '0.5rem', paddingLeft: '1.5rem', fontSize: '0.8rem', color: 'var(--text-muted)' }}>
          <li>Click "Generate Pairing Token" on this dashboard.</li>
          <li>Copy the token and enter it in the Android app's pairing field.</li>
          <li>Tap "Pair Device" on the Android app.</li>
          <li>The app stores a device token securely and uses it for all uploads.</li>
          <li>Use "Revoke Device Token" to revoke access if needed.</li>
        </ol>
      </div>
    </section>
  )
}
