#ifndef MINE_RELAY_FRAME_H
#define MINE_RELAY_FRAME_H

#include <stdbool.h>
#include <stdint.h>

enum { FRAME_SIZE = 28 };

struct reading {
    uint32_t asset_id;
    uint32_t sequence;
    uint64_t observed_ms;
    int16_t temperature_centi_c;
    uint16_t vibration_um_s;
};

/* The caller owns the output buffer. No allocation, I/O or global state. */
bool frame_encode(uint8_t out[static FRAME_SIZE], struct reading sample);

#endif
