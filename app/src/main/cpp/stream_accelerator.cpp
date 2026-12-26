#include "stream_accelerator.hpp"

#include <algorithm>
#include <array>
#include <cctype>
#include <cstring>
#include <fstream>
#include <sstream>
#include <iomanip>

namespace fastdl::accel {

namespace {

inline uint32_t rotr(uint32_t x, uint32_t n) {
    return (x >> n) | (x << (32U - n));
}

constexpr uint32_t kSha256K[64] = {
    0x428a2f98U, 0x71374491U, 0xb5c0fbcfU, 0xe9b5dba5U, 0x3956c25bU, 0x59f111f1U, 0x923f82a4U, 0xab1c5ed5U,
    0xd807aa98U, 0x12835b01U, 0x243185beU, 0x550c7dc3U, 0x72be5d74U, 0x80deb1feU, 0x9bdc06a7U, 0xc19bf174U,
    0xe49b69c1U, 0xefbe4786U, 0x0fc19dc6U, 0x240ca1ccU, 0x2de92c6fU, 0x4a7484aaU, 0x5cb0a9dcU, 0x76f988daU,
    0x983e5152U, 0xa831c66dU, 0xb00327c8U, 0xbf597fc7U, 0xc6e00bf3U, 0xd5a79147U, 0x06ca6351U, 0x14292967U,
    0x27b70a85U, 0x2e1b2138U, 0x4d2c6dfcU, 0x53380d13U, 0x650a7354U, 0x766a0abbU, 0x81c2c92eU, 0x92722c85U,
    0xa2bfe8a1U, 0xa81a664bU, 0xc24b8b70U, 0xc76c51a3U, 0xd192e819U, 0xd6990624U, 0xf40e3585U, 0x106aa070U,
    0x19a4c116U, 0x1e376c08U, 0x2748774cU, 0x34b0bcb5U, 0x391c0cb3U, 0x4ed8aa4aU, 0x5b9cca4fU, 0x682e6ff3U,
    0x748f82eeU, 0x78a5636fU, 0x84c87814U, 0x8cc70208U, 0x90befffaU, 0xa4506cebU, 0xbef9a3f7U, 0xc67178f2U
};

struct Sha256Ctx {
    uint32_t state[8];
    uint64_t bitlen;
    uint8_t data[64];
    size_t datalen;

    void init() {
        datalen = 0;
        bitlen = 0;
        state[0] = 0x6a09e667U;
        state[1] = 0xbb67ae85U;
        state[2] = 0x3c6ef372U;
        state[3] = 0xa54ff53aU;
        state[4] = 0x510e527fU;
        state[5] = 0x9b05688cU;
        state[6] = 0x1f83d9abU;
        state[7] = 0x5be0cd19U;
    }

    void transform() {
        uint32_t m[64];
        for (int i = 0, j = 0; i < 16; ++i, j += 4) {
            m[i] = (static_cast<uint32_t>(data[j]) << 24) |
                   (static_cast<uint32_t>(data[j + 1]) << 16) |
                   (static_cast<uint32_t>(data[j + 2]) << 8) |
                   static_cast<uint32_t>(data[j + 3]);
        }
        for (int i = 16; i < 64; ++i) {
            uint32_t s0 = rotr(m[i - 15], 7) ^ rotr(m[i - 15], 18) ^ (m[i - 15] >> 3);
            uint32_t s1 = rotr(m[i - 2], 17) ^ rotr(m[i - 2], 19) ^ (m[i - 2] >> 10);
            m[i] = m[i - 16] + s0 + m[i - 7] + s1;
        }
        uint32_t a = state[0], b = state[1], c = state[2], d = state[3];
        uint32_t e = state[4], f = state[5], g = state[6], h = state[7];
        for (int i = 0; i < 64; ++i) {
            uint32_t S1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
            uint32_t ch = (e & f) ^ ((~e) & g);
            uint32_t temp1 = h + S1 + ch + kSha256K[i] + m[i];
            uint32_t S0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
            uint32_t maj = (a & b) ^ (a & c) ^ (b & c);
            uint32_t temp2 = S0 + maj;
            h = g;
            g = f;
            f = e;
            e = d + temp1;
            d = c;
            c = b;
            b = a;
            a = temp1 + temp2;
        }
        state[0] += a; state[1] += b; state[2] += c; state[3] += d;
        state[4] += e; state[5] += f; state[6] += g; state[7] += h;
    }

    void update(const uint8_t* buf, size_t len) {
        for (size_t i = 0; i < len; ++i) {
            data[datalen++] = buf[i];
            if (datalen == 64) {
                transform();
                bitlen += 512;
                datalen = 0;
            }
        }
    }

    void final(uint8_t hash[32]) {
        size_t i = datalen;
        if (datalen < 56) {
            data[i++] = 0x80;
            while (i < 56) data[i++] = 0x00;
        } else {
            data[i++] = 0x80;
            while (i < 64) data[i++] = 0x00;
            transform();
            std::memset(data, 0, 56);
        }
        bitlen += datalen * 8ULL;
        data[63] = static_cast<uint8_t>(bitlen);
        data[62] = static_cast<uint8_t>(bitlen >> 8);
        data[61] = static_cast<uint8_t>(bitlen >> 16);
        data[60] = static_cast<uint8_t>(bitlen >> 24);
        data[59] = static_cast<uint8_t>(bitlen >> 32);
        data[58] = static_cast<uint8_t>(bitlen >> 40);
        data[57] = static_cast<uint8_t>(bitlen >> 48);
        data[56] = static_cast<uint8_t>(bitlen >> 56);
        transform();
        for (int j = 0; j < 8; ++j) {
            hash[j * 4]     = static_cast<uint8_t>((state[j] >> 24) & 0xFF);
            hash[j * 4 + 1] = static_cast<uint8_t>((state[j] >> 16) & 0xFF);
            hash[j * 4 + 2] = static_cast<uint8_t>((state[j] >> 8) & 0xFF);
            hash[j * 4 + 3] = static_cast<uint8_t>(state[j] & 0xFF);
        }
    }
};

std::vector<int32_t> parse_version_parts(const std::string& ver) {
    std::vector<int32_t> parts;
    int32_t current = 0;
    bool in_num = false;
    for (unsigned char ch : ver) {
        if (std::isdigit(ch)) {
            in_num = true;
            current = current * 10 + (ch - '0');
        } else {
            if (in_num) {
                parts.push_back(current);
                current = 0;
                in_num = false;
            }
            if (ch == '-' || ch == '+') {
                break; // ignore pre-release / build tags after numbers if present
            }
        }
    }
    if (in_num) {
        parts.push_back(current);
    }
    return parts;
}

} // namespace

std::string extract_first_http_url(const std::string& raw_text) {
    if (raw_text.empty()) return "";
    size_t pos = raw_text.find("https://");
    if (pos == std::string::npos) {
        pos = raw_text.find("http://");
    }
    if (pos == std::string::npos) return "";

    size_t end = pos;
    while (end < raw_text.size()) {
        unsigned char c = static_cast<unsigned char>(raw_text[end]);
        if (c <= 0x20 || c == '"' || c == '\'' || c == '<' || c == '>' || c == ')' || c == ']') {
            break;
        }
        ++end;
    }
    std::string url = raw_text.substr(pos, end - pos);
    while (!url.empty() && (url.back() == '.' || url.back() == ',' || url.back() == ';')) {
        url.pop_back();
    }
    return url;
}

std::string sanitize_media_filename(const std::string& raw_title, const std::string& fallback_name) {
    std::string out;
    out.reserve(96);
    bool last_space = false;
    for (unsigned char c : raw_title) {
        if (c < 0x20 || c == '/' || c == '\\' || c == ':' || c == '*' ||
            c == '?' || c == '"' || c == '<' || c == '>' || c == '|') {
            if (!last_space && !out.empty()) {
                out.push_back(' ');
                last_space = true;
            }
        } else if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
            if (!last_space && !out.empty()) {
                out.push_back(' ');
                last_space = true;
            }
        } else {
            out.push_back(static_cast<char>(c));
            last_space = false;
        }
        if (out.size() >= 84) break;
    }
    while (!out.empty() && (out.back() == ' ' || out.back() == '.')) {
        out.pop_back();
    }
    if (out.empty()) {
        return fallback_name;
    }
    return out;
}

uint32_t update_crc32(uint32_t prev_crc, const uint8_t* data, size_t len) {
    uint32_t crc = ~prev_crc;
    for (size_t i = 0; i < len; ++i) {
        crc ^= data[i];
        for (int b = 0; b < 8; ++b) {
            uint32_t mask = -(crc & 1U);
            crc = (crc >> 1) ^ (0xEDB88320U & mask);
        }
    }
    return ~crc;
}

std::string sha256_file_hex(const std::string& file_path) {
    std::ifstream ifs(file_path, std::ios::binary);
    if (!ifs.is_open()) return "";
    Sha256Ctx ctx{};
    ctx.init();
    std::array<uint8_t, 32768> buf{};
    while (ifs.good()) {
        ifs.read(reinterpret_cast<char*>(buf.data()), static_cast<std::streamsize>(buf.size()));
        std::streamsize got = ifs.gcount();
        if (got > 0) {
            ctx.update(buf.data(), static_cast<size_t>(got));
        }
    }
    uint8_t digest[32];
    ctx.final(digest);
    std::ostringstream oss;
    for (int i = 0; i < 32; ++i) {
        oss << std::hex << std::setw(2) << std::setfill('0') << static_cast<int>(digest[i]);
    }
    return oss.str();
}

std::vector<int64_t> compute_transfer_metrics(
    int64_t bytes_done,
    int64_t total_bytes,
    int64_t delta_bytes,
    int64_t delta_ms,
    int64_t prev_ema_bps
) {
    int64_t inst_bps = 0;
    if (delta_ms > 0 && delta_bytes > 0) {
        inst_bps = (delta_bytes * 1000LL) / delta_ms;
    }
    int64_t ema_bps = prev_ema_bps;
    if (inst_bps > 0) {
        ema_bps = (prev_ema_bps <= 0) ? inst_bps : ((prev_ema_bps * 7LL + inst_bps * 3LL) / 10LL);
    }
    int64_t progress_pct = 0;
    if (total_bytes > 0 && bytes_done > 0) {
        progress_pct = std::min<int64_t>(100LL, (bytes_done * 100LL) / total_bytes);
    }
    int64_t eta_sec = -1;
    if (total_bytes > bytes_done && ema_bps > 0) {
        eta_sec = (total_bytes - bytes_done) / ema_bps;
    }
    return {progress_pct, ema_bps, eta_sec};
}

int32_t compare_semver_versions(const std::string& current_ver, const std::string& remote_ver) {
    auto a = parse_version_parts(current_ver);
    auto b = parse_version_parts(remote_ver);
    size_t max_len = std::max(a.size(), b.size());
    for (size_t i = 0; i < max_len; ++i) {
        int32_t va = (i < a.size()) ? a[i] : 0;
        int32_t vb = (i < b.size()) ? b[i] : 0;
        if (vb > va) return 1;
        if (vb < va) return -1;
    }
    return 0;
}

int64_t estimate_media_bytes(int32_t duration_sec, int32_t bitrate_kbps) {
    if (duration_sec <= 0 || bitrate_kbps <= 0) return 0;
    return (static_cast<int64_t>(duration_sec) * static_cast<int64_t>(bitrate_kbps) * 1000LL) / 8LL;
}

} // namespace fastdl::accel
