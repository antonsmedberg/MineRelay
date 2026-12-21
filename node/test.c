#include "frame.h"

#include <assert.h>
#include <string.h>

int main(void)
{
    static const uint8_t expected[FRAME_SIZE] = {
        0x4d, 0x52, 0x01, 0x00, 0, 0, 0, 0x2a, 0, 0, 0, 7,
        0, 0, 1, 0xa2, 0x98, 0x79, 0x0e, 0, 0xfb, 0x1e, 0x0c, 0x30, 0xa4, 0xc0, 0xbc, 0xdd
    };
    uint8_t bytes[FRAME_SIZE];
    struct reading sample = {42, 7, UINT64_C(1797854400000), -1250, 3120};
    assert(frame_encode(bytes, sample));
    assert(memcmp(expected, bytes, sizeof bytes) == 0);
    sample.asset_id = 0;
    assert(!frame_encode(bytes, sample));
    sample.asset_id = UINT32_MAX;
    sample.observed_ms = UINT64_MAX;
    assert(!frame_encode(bytes, sample));
    return 0;
}
