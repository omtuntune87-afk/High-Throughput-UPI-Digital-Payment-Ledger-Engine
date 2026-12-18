# API Versioning & Backward Compatibility (SIMULATED)

- All public APIs are prefixed with `/api/v1`.
- Backward-compatible changes within v1: additive fields, new endpoints, new optional request fields.
- Breaking changes (removal/rename/semantic change) require `/api/v2` or explicit versioned endpoint.
- Error schema (`ApiError`) is stable within v1; new fields may be added.
- Idempotency-Key header contract remains stable for payment creation endpoints.
