'use strict';

/**
 * Pure streaming parser for Sony Camera Remote API LiveView packets:
 * - 8-byte Common Header:
 *     [0] = 0xFF (start byte)
 *     [1] = payloadType (0x01 = JPEG image, 0x02 = Liveview Frame Info)
 *     [2..3] = sequenceNumber (uint16 BE)
 *     [4..7] = timestamp (uint32 BE)
 * - 128-byte Payload Header:
 *     [0..3] = 0x24 0x35 0x68 0x79 (start code)
 *     [4..6] = payloadSize (uint24 BE)
 *     [7]    = paddingSize (uint8)
 *     For payloadType 0x02:
 *       [8..11]  = reserved (4 bytes)
 *       [12]     = version major
 *       [13]     = version minor
 *       [14..15] = frameCount (uint16 BE)
 *       [16..17] = singleFrameDataSize (uint16 BE, typically 16)
 * - Payload bytes (payloadSize) + Padding bytes (paddingSize)
 */

const COMMON_HEADER_SIZE = 8;
const PAYLOAD_HEADER_SIZE = 128;
const TOTAL_HEADER_SIZE = COMMON_HEADER_SIZE + PAYLOAD_HEADER_SIZE;

function parseSonyFrameInfoPayload(payload, frameCountHint) {
  const frames = [];
  const stride = 16;
  const maxByLen = Math.floor(payload.length / stride);
  const count = Math.min(
    maxByLen,
    typeof frameCountHint === 'number' && frameCountHint > 0 ? frameCountHint : maxByLen,
  );

  for (let i = 0; i < count; i++) {
    const off = i * stride;
    if (off + 10 > payload.length) break;

    const leftRaw = payload.readUInt16BE(off);
    const topRaw = payload.readUInt16BE(off + 2);
    const rightRaw = payload.readUInt16BE(off + 4);
    const bottomRaw = payload.readUInt16BE(off + 6);
    const categoryByte = payload[off + 8];
    const statusByte = payload[off + 9];

    if (rightRaw <= leftRaw || bottomRaw <= topRaw) continue;

    const clamp01 = (v) => Math.max(0, Math.min(1, v / 10000));
    const category =
      categoryByte === 0x01
        ? 'contrast_af'
        : categoryByte === 0x02
          ? 'phase_af'
          : categoryByte === 0x04
            ? 'face'
            : categoryByte === 0x05
              ? 'tracking'
              : 'contrast_af';

    const status =
      statusByte === 0x02
        ? 'main'
        : statusByte === 0x03
          ? 'focused'
          : statusByte === 0x04
            ? 'selected'
            : 'normal';

    frames.push({
      left: clamp01(leftRaw),
      top: clamp01(topRaw),
      right: clamp01(rightRaw),
      bottom: clamp01(bottomRaw),
      category,
      status,
    });
  }

  return frames;
}

class SonyLiveViewStreamParser {
  constructor(callbacks = {}) {
    this.onJpeg = callbacks.onJpeg || (() => {});
    this.onFrameInfo = callbacks.onFrameInfo || (() => {});
    this.buffer = Buffer.alloc(0);
  }

  reset() {
    this.buffer = Buffer.alloc(0);
  }

  push(chunk) {
    if (!chunk || chunk.length === 0) return;
    this.buffer = this.buffer.length === 0 ? Buffer.from(chunk) : Buffer.concat([this.buffer, chunk]);

    // Hard safety cap against malformed stream flooding memory (8 MB)
    if (this.buffer.length > 8 * 1024 * 1024) {
      this.buffer = Buffer.alloc(0);
      return;
    }

    while (this.buffer.length >= TOTAL_HEADER_SIZE) {
      // Find Sony common header start byte 0xFF
      if (this.buffer[0] !== 0xff) {
        const nextIdx = this.buffer.indexOf(0xff);
        if (nextIdx === -1) {
          this.buffer = Buffer.alloc(0);
          return;
        }
        this.buffer = this.buffer.subarray(nextIdx);
        if (this.buffer.length < TOTAL_HEADER_SIZE) return;
      }

      // Verify Sony 4-byte payload header magic 0x24 0x35 0x68 0x79
      const validMagic =
        this.buffer[8] === 0x24 &&
        this.buffer[9] === 0x35 &&
        this.buffer[10] === 0x68 &&
        this.buffer[11] === 0x79;

      if (!validMagic) {
        // Resync from next byte
        this.buffer = this.buffer.subarray(1);
        continue;
      }

      const payloadType = this.buffer[1];
      const seq = this.buffer.readUInt16BE(2);
      const timestamp = this.buffer.readUInt32BE(4);
      const payloadSize =
        (this.buffer[12] << 16) | (this.buffer[13] << 8) | this.buffer[14];
      const paddingSize = this.buffer[15];

      if (payloadSize > 4 * 1024 * 1024) {
        // Corrupted frame size — skip header start byte and resync
        this.buffer = this.buffer.subarray(1);
        continue;
      }

      const totalPacketLen = TOTAL_HEADER_SIZE + payloadSize + paddingSize;
      if (this.buffer.length < totalPacketLen) {
        // Wait for remaining TCP chunks
        return;
      }

      const payload = Buffer.from(
        this.buffer.subarray(TOTAL_HEADER_SIZE, TOTAL_HEADER_SIZE + payloadSize),
      );

      if (payloadType === 0x01 && payload.length > 2) {
        this.onJpeg(payload, seq, timestamp);
      } else if (payloadType === 0x02) {
        const frameCount = this.buffer.readUInt16BE(8 + 14);
        const frames = parseSonyFrameInfoPayload(payload, frameCount);
        this.onFrameInfo(frames, seq, timestamp);
      }

      this.buffer = this.buffer.subarray(totalPacketLen);
    }
  }
}

module.exports = {
  COMMON_HEADER_SIZE,
  PAYLOAD_HEADER_SIZE,
  TOTAL_HEADER_SIZE,
  parseSonyFrameInfoPayload,
  SonyLiveViewStreamParser,
};
