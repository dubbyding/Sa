package com.rajmaharjan.serialization

/**
 * Thrown by the binary codec ([BinaryCodec]) for any malformed, truncated,
 * over-long, or otherwise un-decodable wire input (AC-27).
 *
 * The codec is a hard trust boundary: bytes arriving off a BLE link are
 * untrusted. Every decode failure — including low-level
 * [java.nio.BufferUnderflowException], [IndexOutOfBoundsException], a bad
 * message-type tag, an unknown enum byte, a negative or over-long length prefix,
 * or a ttl out of range — is wrapped in this single typed exception so callers
 * can drop the packet without crashing the mesh node (GUARDS "Async/Protocol
 * Stability": validate payloads before side effects; never let a raw runtime
 * exception escape the serialization layer).
 *
 * Encode-side programming errors (e.g. a ttl the producer set out of range) are
 * also surfaced as this exception so the contract has a single failure type.
 */
class SerializationException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
