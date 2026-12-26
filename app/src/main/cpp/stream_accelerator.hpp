#ifndef FASTDL_STREAM_ACCELERATOR_HPP
#define FASTDL_STREAM_ACCELERATOR_HPP

#include <cstdint>
#include <string>
#include <vector>

namespace fastdl::accel {

std::string extract_first_http_url(const std::string& raw_text);
std::string sanitize_media_filename(const std::string& raw_title, const std::string& fallback_name);
uint32_t update_crc32(uint32_t prev_crc, const uint8_t* data, size_t len);
std::string sha256_file_hex(const std::string& file_path);
std::vector<int64_t> compute_transfer_metrics(
    int64_t bytes_done,
    int64_t total_bytes,
    int64_t delta_bytes,
    int64_t delta_ms,
    int64_t prev_ema_bps
);
int32_t compare_semver_versions(const std::string& current_ver, const std::string& remote_ver);
int64_t estimate_media_bytes(int32_t duration_sec, int32_t bitrate_kbps);

} // namespace fastdl::accel

#endif // FASTDL_STREAM_ACCELERATOR_HPP
