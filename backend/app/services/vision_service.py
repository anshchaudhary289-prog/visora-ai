"""
Provider-independent AI vision service for Visora AI.

Supports multiple vision AI providers (Groq, Google Gemini) through a
unified interface. A mock provider is available for development and
testing without requiring paid API keys.

API keys are read exclusively from backend environment variables and are
never exposed to the frontend, logs, or version control.
"""

import base64
import asyncio
import os
from abc import ABC, abstractmethod
from typing import Optional

import httpx
from PIL import Image
from io import BytesIO


class VisionProviderError(Exception):
    """Raised when a vision provider fails to process an image."""
    pass


class VisionProvider(ABC):
    """Abstract base class for AI vision providers."""

    @abstractmethod
    async def analyze_image(
        self,
        image_bytes: bytes,
        image_format: str,
        question: Optional[str] = None,
    ) -> dict:
        """Analyze an image and return structured results.

        Returns a dict with keys:
            success (bool), provider (str), model (str|None),
            analysis (str|None), error (str|None)
        """
        pass

    @abstractmethod
    def is_configured(self) -> bool:
        """Return True if the provider has valid API credentials."""
        pass


class GroqVisionProvider(VisionProvider):
    """Groq vision API provider using the OpenAI-compatible chat completions endpoint."""

    def __init__(self):
        self.api_key = os.getenv("GROQ_API_KEY", "")
        # Current Groq vision models (verified Dec 2026):
        #   llama-3.2-11b-vision-preview  (efficient)
        #   llama-3.2-90b-vision-preview  (high-capacity)
        self.model = os.getenv("GROQ_VISION_MODEL", "llama-3.2-11b-vision-preview")
        self.base_url = "https://api.groq.com/openai/v1/chat/completions"
        self.timeout = float(os.getenv("AI_VISION_TIMEOUT", "30"))

    def is_configured(self) -> bool:
        return bool(self.api_key)

    async def analyze_image(
        self,
        image_bytes: bytes,
        image_format: str,
        question: Optional[str] = None,
    ) -> dict:
        if not self.is_configured():
            return {
                "success": False,
                "provider": "groq",
                "model": self.model,
                "analysis": None,
                "error": "Groq API key not configured. Set GROQ_API_KEY in backend .env",
            }

        prompt = question or "Describe this image in detail."

        base64_image = base64.b64encode(image_bytes).decode("utf-8")
        data_url = f"data:image/{image_format};base64,{base64_image}"

        messages = [
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": prompt},
                    {"type": "image_url", "image_url": {"url": data_url}},
                ],
            }
        ]

        try:
            async with httpx.AsyncClient(timeout=self.timeout) as client:
                response = await client.post(
                    self.base_url,
                    headers={
                        "Authorization": f"Bearer {self.api_key}",
                        "Content-Type": "application/json",
                    },
                    json={
                        "model": self.model,
                        "messages": messages,
                        "max_tokens": 1000,
                        "temperature": 0.7,
                    },
                )
        except httpx.TimeoutException:
            return {
                "success": False,
                "provider": "groq",
                "model": self.model,
                "analysis": None,
                "error": "Groq API request timed out.",
            }
        except httpx.RequestError as exc:
            return {
                "success": False,
                "provider": "groq",
                "model": self.model,
                "analysis": None,
                "error": f"Groq API request failed: {str(exc)}",
            }

        if response.status_code != 200:
            return {
                "success": False,
                "provider": "groq",
                "model": self.model,
                "analysis": None,
                "error": f"Groq API error (HTTP {response.status_code}): {response.text[:200]}",
            }

        try:
            data = response.json()
            content = data["choices"][0]["message"]["content"]
        except (KeyError, IndexError, ValueError) as exc:
            return {
                "success": False,
                "provider": "groq",
                "model": self.model,
                "analysis": None,
                "error": f"Failed to parse Groq API response: {str(exc)}",
            }

        return {
            "success": True,
            "provider": "groq",
            "model": self.model,
            "analysis": content,
            "error": None,
        }


class GeminiVisionProvider(VisionProvider):
    """Google Gemini vision API provider using the generateContent REST endpoint."""

    def __init__(self):
        self.api_key = os.getenv("GEMINI_API_KEY", "")
        # Current Gemini vision models (verified Dec 2026):
        #   gemini-1.5-flash  (fast, cost-effective, multimodal)
        #   gemini-1.5-pro    (stronger reasoning, multimodal)
        self.model = os.getenv("GEMINI_VISION_MODEL", "gemini-1.5-flash")
        self.base_url = (
            f"https://generativelanguage.googleapis.com/v1beta/models/"
            f"{self.model}:generateContent"
        )
        self.timeout = float(os.getenv("AI_VISION_TIMEOUT", "30"))

    def is_configured(self) -> bool:
        return bool(self.api_key)

    async def analyze_image(
        self,
        image_bytes: bytes,
        image_format: str,
        question: Optional[str] = None,
    ) -> dict:
        if not self.is_configured():
            return {
                "success": False,
                "provider": "gemini",
                "model": self.model,
                "analysis": None,
                "error": "Gemini API key not configured. Set GEMINI_API_KEY in backend .env",
            }

        prompt = question or "Describe this image in detail."

        base64_image = base64.b64encode(image_bytes).decode("utf-8")

        contents = [
            {
                "parts": [
                    {"text": prompt},
                    {
                        "inline_data": {
                            "mime_type": f"image/{image_format}",
                            "data": base64_image,
                        }
                    },
                ]
            }
        ]

        try:
            async with httpx.AsyncClient(timeout=self.timeout) as client:
                response = await client.post(
                    f"{self.base_url}?key={self.api_key}",
                    headers={"Content-Type": "application/json"},
                    json={"contents": contents},
                )
        except httpx.TimeoutException:
            return {
                "success": False,
                "provider": "gemini",
                "model": self.model,
                "analysis": None,
                "error": "Gemini API request timed out.",
            }
        except httpx.RequestError as exc:
            return {
                "success": False,
                "provider": "gemini",
                "model": self.model,
                "analysis": None,
                "error": f"Gemini API request failed: {str(exc)}",
            }

        if response.status_code != 200:
            return {
                "success": False,
                "provider": "gemini",
                "model": self.model,
                "analysis": None,
                "error": f"Gemini API error (HTTP {response.status_code}): {response.text[:200]}",
            }

        try:
            data = response.json()
            parts = data.get("candidates", [{}])[0].get("content", {}).get("parts", [])
            content = ""
            for part in parts:
                if "text" in part:
                    content += part["text"]
            if not content:
                content = "(No text content returned by Gemini)"
        except (KeyError, IndexError, ValueError) as exc:
            return {
                "success": False,
                "provider": "gemini",
                "model": self.model,
                "analysis": None,
                "error": f"Failed to parse Gemini API response: {str(exc)}",
            }

        return {
            "success": True,
            "provider": "gemini",
            "model": self.model,
            "analysis": content,
            "error": None,
        }


class MockVisionProvider(VisionProvider):
    """Mock vision provider for development and testing without API keys.

    Returns a deterministic placeholder analysis. No network calls are made.
    """

    def __init__(self):
        self.model = "mock-vision-model"

    def is_configured(self) -> bool:
        return True

    async def analyze_image(
        self,
        image_bytes: bytes,
        image_format: str,
        question: Optional[str] = None,
    ) -> dict:
        # Simulate a small processing delay to mimic a real API call.
        await asyncio.sleep(0.5)

        question_text = question or "Describe this image in detail."
        return {
            "success": True,
            "provider": "mock",
            "model": self.model,
            "analysis": (
                f"[Mock AI Analysis] Received a {image_format.upper()} image "
                f"({len(image_bytes)} bytes).\n\n"
                f"Question: {question_text}\n\n"
                "Note: No AI provider API key is configured. "
                "Set GROQ_API_KEY or GEMINI_API_KEY in backend/.env to enable "
                "real AI vision analysis.\n\n"
                "(This is a placeholder response for development only.)"
            ),
            "error": None,
        }


_PROVIDER_REGISTRY = {
    "groq": GroqVisionProvider,
    "gemini": GeminiVisionProvider,
    "mock": MockVisionProvider,
}


def get_vision_provider(provider_name: Optional[str] = None) -> VisionProvider:
    """Factory function to resolve the configured vision provider.

    Priority:
      1. The `provider_name` argument (useful for testing).
      2. The AI_VISION_PROVIDER environment variable.
      3. Fallback to "mock" (safe default that requires no API key).
    """
    name = (provider_name or os.getenv("AI_VISION_PROVIDER", "mock")).lower()
    provider_class = _PROVIDER_REGISTRY.get(name, MockVisionProvider)
    return provider_class()


def get_available_providers() -> dict:
    """Return a mapping of provider name -> configured status (for health checks)."""
    return {
        name: cls().is_configured() for name, cls in _PROVIDER_REGISTRY.items()
    }
