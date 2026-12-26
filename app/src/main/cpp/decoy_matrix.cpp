#include <cstdint>

namespace fastdl::shadow {

static const uint32_t kShadowLookup[16] = {
    0xA3194F21U, 0x71E4C9B3U, 0x55D2801AU, 0x9C0B3F77U,
    0x3E8A12D4U, 0xF09142B8U, 0x62C79A0EU, 0x18B54C33U,
    0xD4728E11U, 0x89A05F62U, 0x4C31B9D7U, 0x20E871A5U,
    0xBE54D309U, 0x076AF1C2U, 0xE293084CU, 0x5D17C69FU
};

uint32_t compute_guard_matrix(uint32_t input, uint32_t round_count) {
    uint32_t acc = input ^ 0x6D2B79F5U;
    uint32_t rounds = (round_count & 0x0FU) + 4U;
    for (uint32_t i = 0; i < rounds; ++i) {
        acc = (acc << 7) | (acc >> 25);
        acc ^= kShadowLookup[(acc + i) & 0x0FU];
        acc += 0x9E3779B9U;
    }
    return acc;
}

} // namespace fastdl::shadow
