#ifndef FASTDL_CRYPTO_VAULT_HPP
#define FASTDL_CRYPTO_VAULT_HPP

#include <cstdint>
#include <string>
#include <vector>

namespace fastdl::vault {

enum class VaultSlot : int32_t {
    WHATSAPP_WA_URL = 0,
    SUPPORT_EMAIL = 1,
    UPDATE_RAW_JSON_URL = 2,
    UPDATE_RELEASES_API_URL = 3,
    GITHUB_REPO_HTML_URL = 4,
    DEVELOPER_CREDIT = 5,
    POWERED_BY_CREDIT = 6,
    FALLBACK_RELAY_URL = 7,
    BACKUP_RELAY_URL = 8
};

std::string resolve_vault_slot(int32_t slot_id, uint32_t caller_token);
bool verify_runtime_integrity(const std::string& package_name, int32_t version_code);
uint32_t compute_session_seal(const std::string& seed);

} // namespace fastdl::vault

#endif // FASTDL_CRYPTO_VAULT_HPP
