"""
Authentication dependency for Visora AI backend.

Provides a FastAPI dependency that validates device tokens on protected
endpoints (frame upload, image analysis). Pairing and token management
endpoints are handled separately.

API keys for AI providers remain in backend environment variables only.
"""

from fastapi import Depends, HTTPException, status
from fastapi.security import HTTPBearer, HTTPAuthorizationCredentials

from app.services.pairing_store import PairingStore

# HTTP Bearer token scheme for device token authentication
device_token_scheme = HTTPBearer(auto_error=False)

# This will be set by main.py after PairingStore is instantiated
_pairing_store: "PairingStore" = None


def init_auth(pairing_store: "PairingStore") -> None:
    """Initialize the auth module with a PairingStore instance."""
    global _pairing_store
    _pairing_store = pairing_store


def get_pairing_store() -> "PairingStore":
    """Get the pairing store instance."""
    if _pairing_store is None:
        raise RuntimeError("Auth not initialized: pairing store is None")
    return _pairing_store


async def get_current_device(
    credentials: HTTPAuthorizationCredentials = Depends(device_token_scheme),
) -> dict:
    """
    FastAPI dependency that validates a device token from the Authorization header.

    Usage:
        @app.post("/protected")
        async def endpoint(current_device: dict = Depends(get_current_device)):
            ...

    Returns device info dict on success, raises HTTPException 401 on failure.
    """
    if credentials is None or credentials.credentials is None:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Missing device token. Include Authorization: Bearer <token> header.",
            headers={"WWW-Authenticate": "Bearer"},
        )

    token = credentials.credentials
    store = get_pairing_store()
    device = store.validate_device_token(token)

    if device is None:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or revoked device token.",
            headers={"WWW-Authenticate": "Bearer"},
        )

    return device


def require_device_auth(
    credentials: HTTPAuthorizationCredentials = Depends(device_token_scheme),
) -> dict:
    """
    Alias for get_current_device. Use this as a FastAPI dependency.
    """
    return get_current_device(credentials)
