"""Grab'em embedded Python extraction package."""

SCHEMA_VERSION = "1.0"


class GrabCancelledError(Exception):
    """Raised when Kotlin cancels an active probe or download job."""


class GrabExtractorError(Exception):
    """Domain error with standardized Grab'em error code."""

    def __init__(
        self,
        code: str,
        message: str,
        platform: str = "GENERIC",
        retryable: bool = False,
        http_status: int | None = None,
    ) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.platform = platform
        self.retryable = retryable
        self.http_status = http_status
