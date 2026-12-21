#include "frame.h"

#include <stdio.h>

/* Simulated bearing on conveyor 42, reporting while the gateway is offline. */
int main(void)
{
    const struct reading sample = {
        .asset_id = 42,
        .sequence = 7,
        .observed_ms = UINT64_C(1797854400000),
        .temperature_centi_c = -1250,
        .vibration_um_s = 3120,
    };
    uint8_t bytes[FRAME_SIZE];
    if (!frame_encode(bytes, sample)) {
        return 1;
    }
    return fwrite(bytes, 1, sizeof bytes, stdout) == sizeof bytes && fflush(stdout) == 0 ? 0 : 1;
}
