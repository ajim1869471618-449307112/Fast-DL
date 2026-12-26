#include <jni.h>
#include <string>
#include <vector>

#include "crypto_vault.hpp"
#include "stream_accelerator.hpp"

namespace fastdl::shadow {
uint32_t compute_guard_matrix(uint32_t input, uint32_t round_count);
}

namespace {

std::string jstring_to_std(JNIEnv* env, jstring jstr) {
    if (jstr == nullptr) return "";
    const char* chars = env->GetStringUTFChars(jstr, nullptr);
    if (chars == nullptr) return "";
    std::string out(chars);
    env->ReleaseStringUTFChars(jstr, chars);
    return out;
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_azim_fast_dl_d3y_vault_NativeCoreBridge_nResolveVaultSlot(
    JNIEnv* env,
    jclass /* clazz */,
    jint slot_id,
    jint caller_token
) {
    std::string resolved = fastdl::vault::resolve_vault_slot(
        static_cast<int32_t>(slot_id),
        static_cast<uint32_t>(caller_token)
    );
    return env->NewStringUTF(resolved.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_azim_fast_dl_d3y_vault_NativeCoreBridge_nVerifyIntegrity(
    JNIEnv* env,
    jclass /* clazz */,
    jstring package_name,
    jint version_code
) {
    std::string pkg = jstring_to_std(env, package_name);
    bool ok = fastdl::vault::verify_runtime_integrity(pkg, static_cast<int32_t>(version_code));
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_azim_fast_dl_d3y_vault_NativeCoreBridge_nComputeSessionSeal(
    JNIEnv* env,
    jclass /* clazz */,
    jstring seed
) {
    std::string s = jstring_to_std(env, seed);
    uint32_t seal = fastdl::vault::compute_session_seal(s);
    uint32_t guarded = fastdl::shadow::compute_guard_matrix(seal, 6U);
    return static_cast<jint>(guarded);
}

JNIEXPORT jstring JNICALL
Java_com_azim_fast_dl_d3y_vault_NativeCoreBridge_nExtractFirstUrl(
    JNIEnv* env,
    jclass /* clazz */,
    jstring raw_text
) {
    std::string input = jstring_to_std(env, raw_text);
    std::string url = fastdl::accel::extract_first_http_url(input);
    return env->NewStringUTF(url.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_azim_fast_dl_d3y_vault_NativeCoreBridge_nSanitizeFileName(
    JNIEnv* env,
    jclass /* clazz */,
    jstring raw_title,
    jstring fallback_name
) {
    std::string title = jstring_to_std(env, raw_title);
    std::string fallback = jstring_to_std(env, fallback_name);
    std::string clean = fastdl::accel::sanitize_media_filename(title, fallback);
    return env->NewStringUTF(clean.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_azim_fast_dl_d3y_vault_NativeCoreBridge_nSha256File(
    JNIEnv* env,
    jclass /* clazz */,
    jstring file_path
) {
    std::string path = jstring_to_std(env, file_path);
    std::string hex = fastdl::accel::sha256_file_hex(path);
    return env->NewStringUTF(hex.c_str());
}

JNIEXPORT jlongArray JNICALL
Java_com_azim_fast_dl_d3y_vault_NativeCoreBridge_nComputeTransferMetrics(
    JNIEnv* env,
    jclass /* clazz */,
    jlong bytes_done,
    jlong total_bytes,
    jlong delta_bytes,
    jlong delta_ms,
    jlong prev_ema_bps
) {
    auto metrics = fastdl::accel::compute_transfer_metrics(
        static_cast<int64_t>(bytes_done),
        static_cast<int64_t>(total_bytes),
        static_cast<int64_t>(delta_bytes),
        static_cast<int64_t>(delta_ms),
        static_cast<int64_t>(prev_ema_bps)
    );
    jlongArray arr = env->NewLongArray(3);
    if (arr != nullptr) {
        jlong vals[3] = {
            static_cast<jlong>(metrics[0]),
            static_cast<jlong>(metrics[1]),
            static_cast<jlong>(metrics[2])
        };
        env->SetLongArrayRegion(arr, 0, 3, vals);
    }
    return arr;
}

JNIEXPORT jint JNICALL
Java_com_azim_fast_dl_d3y_vault_NativeCoreBridge_nCompareVersions(
    JNIEnv* env,
    jclass /* clazz */,
    jstring current_ver,
    jstring remote_ver
) {
    std::string cur = jstring_to_std(env, current_ver);
    std::string rem = jstring_to_std(env, remote_ver);
    return static_cast<jint>(fastdl::accel::compare_semver_versions(cur, rem));
}

JNIEXPORT jlong JNICALL
Java_com_azim_fast_dl_d3y_vault_NativeCoreBridge_nEstimateMediaBytes(
    JNIEnv* env,
    jclass /* clazz */,
    jint duration_sec,
    jint bitrate_kbps
) {
    return static_cast<jlong>(
        fastdl::accel::estimate_media_bytes(
            static_cast<int32_t>(duration_sec),
            static_cast<int32_t>(bitrate_kbps)
        )
    );
}

JNIEXPORT jint JNICALL
Java_com_azim_fast_dl_d3y_vault_NativeCoreBridge_nUpdateCrc32(
    JNIEnv* env,
    jclass /* clazz */,
    jint prev_crc,
    jbyteArray buffer,
    jint length
) {
    if (buffer == nullptr || length <= 0) return prev_crc;
    jbyte* ptr = env->GetByteArrayElements(buffer, nullptr);
    if (ptr == nullptr) return prev_crc;
    uint32_t next = fastdl::accel::update_crc32(
        static_cast<uint32_t>(prev_crc),
        reinterpret_cast<const uint8_t*>(ptr),
        static_cast<size_t>(length)
    );
    env->ReleaseByteArrayElements(buffer, ptr, JNI_ABORT);
    return static_cast<jint>(next);
}

} // extern "C"
