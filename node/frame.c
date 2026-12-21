#include "frame.h"

#include <stddef.h>

static void write_be(uint8_t *out, size_t width, uint64_t value)
{
    while (width > 0) {
        out[--width] = (uint8_t)(value & UINT64_C(0xff));
        value >>= 8;
    }
}

static uint32_t crc32c(const uint8_t *bytes, size_t length)
{
    uint32_t crc = UINT32_MAX;
    for (size_t i = 0; i < length; ++i) {
        crc ^= bytes[i];
        for (unsigned bit = 0; bit < 8; ++bit) {
            uint32_t polynomial = (crc & 1u) ? UINT32_C(0x82f63b78) : 0u;
            crc = (crc >> 1) ^ polynomial;
        }
    }
    return ~crc;
}

bool frame_encode(uint8_t out[static FRAME_SIZE], struct reading sample)
{
    if (sample.asset_id == 0 || sample.observed_ms > UINT64_C(253402300799999)) {
        return false;
    }
    /* Explicit offsets keep the wire format independent of CPU alignment and endianness. */
    write_be(out, 4, UINT32_C(0x4d520100));
    write_be(out + 4, 4, sample.asset_id);
    write_be(out + 8, 4, sample.sequence);
    write_be(out + 12, 8, sample.observed_ms);
    write_be(out + 20, 2, (uint16_t)sample.temperature_centi_c);
    write_be(out + 22, 2, sample.vibration_um_s);
    write_be(out + 24, 4, crc32c(out, 24));
    return true;
}
