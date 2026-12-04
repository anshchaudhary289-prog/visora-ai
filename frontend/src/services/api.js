const API_BASE = import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8000'

async function request(path, options = {}) {
  const response = await fetch(`${API_BASE}${path}`, {
    headers: {
      'Accept': 'application/json',
      ...options.headers,
    },
    ...options,
  })

  if (!response.ok) {
    const errorData = await response.json().catch(() => ({}))
    throw new Error(errorData.detail || `Request failed (${response.status})`)
  }

  return await response.json()
}

export const uploadImage = async (file) => {
  const formData = new FormData()
  formData.append('file', file)

  const response = await fetch(`${API_BASE}/api/capture`, {
    method: 'POST',
    body: formData,
  })

  if (!response.ok) {
    const errorData = await response.json().catch(() => ({}))
    throw new Error(errorData.detail || `Upload failed (${response.status})`)
  }

  return await response.json()
}

export const uploadFrame = async (file, analyze = false) => {
  const formData = new FormData()
  formData.append('file', file)
  formData.append('analyze', analyze.toString())

  return request('/api/frames/upload', {
    method: 'POST',
    body: formData,
  })
}

export const getRecentFrames = async (limit = 20) => {
  return request(`/api/frames/recent?limit=${limit}`)
}

export const getLatestFrame = async (includeImage = false) => {
  return request(`/api/frames/latest?include_image=${includeImage}`)
}

export const getStatus = async () => {
  return request('/api/status')
}

export const analyzeFrame = async (frameId = null) => {
  return request('/api/frames/analyze', {
    method: 'POST',
    body: JSON.stringify({ frame_id: frameId }),
    headers: {
      'Content-Type': 'application/json',
    },
  })
}

export const getAnalysisHistory = async (limit = 20) => {
  return request(`/api/frames/analysis/history?limit=${limit}`)
}

export const getAnalysisStatus = async () => {
  return request('/api/frames/analysis/status')
}

export const toggleAutoAnalysis = async (enabled) => {
  return request('/api/frames/analysis/toggle', {
    method: 'POST',
    body: JSON.stringify({ enabled }),
    headers: {
      'Content-Type': 'application/json',
    },
  })
}

export const setAnalysisInterval = async (seconds) => {
  return request('/api/frames/analysis/interval', {
    method: 'POST',
    body: JSON.stringify({ seconds }),
    headers: {
      'Content-Type': 'application/json',
    },
  })
}

export const generatePairingToken = async () => {
  return request('/api/pairing/generate', {
    method: 'POST',
    body: JSON.stringify({}),
    headers: {
      'Content-Type': 'application/json',
    },
  })
}

export const verifyPairingToken = async (pairingToken, deviceName = 'Android Device') => {
  return request('/api/pairing/verify', {
    method: 'POST',
    body: JSON.stringify({ pairing_token: pairingToken, device_name: deviceName }),
    headers: {
      'Content-Type': 'application/json',
    },
  })
}

export const getPairingStatus = async () => {
  return request('/api/pairing/status')
}

export const listPairedDevices = async () => {
  return request('/api/pairing/devices')
}

export const revokeDeviceToken = async (deviceToken) => {
  return request(`/api/pairing/devices/${encodeURIComponent(deviceToken)}/revoke`, {
    method: 'POST',
  })
}
