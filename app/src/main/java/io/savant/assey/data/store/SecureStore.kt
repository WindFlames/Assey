package io.savant.assey.data.store

import android.content.Context
import android.util.Base64
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/**
 * 本地敏感值（MinerU Token / 翻译与对话 API Key）的加解密，密钥生命周期交给 Tink。
 *
 * 结构是两层：
 * - 数据密钥：AES-256-GCM 的 keyset，由 Tink 生成、可轮转；
 * - keyset 自身经 Master Key 加密后以十六进制存进 [KEYSET_PREFS]；
 * - Master Key 由 Android Keystore 持有，用 `android-keystore://` 引用，进程内不可导出。
 *
 * 相比原先手写 `Cipher`，nonce 生成、密文封装、密钥轮转都由 Tink 负责，
 * 业务代码只关心 `encrypt/decrypt` 和「这段密文属于哪个字段」（AAD）。
 *
 * 密文格式：`t1:` + base64(Tink 密文)。
 * 不带前缀的是旧版手写 AES-GCM 密文，只在升级时读一次，读完由 [SettingsStore] 重写。
 */
class SecureStore(context: Context) {

    private val appContext = context.applicationContext

    /** Tink 初始化失败（Keystore 异常等）时为 null，此时加解密一律返回 null。 */
    private val aead: Aead? by lazy { createAead() }

    /** 本次读取碰到旧格式密文时置位，[SettingsStore] 据此把整份设置重写一遍。 */
    var upgradedFromLegacy: Boolean = false
        private set

    fun encrypt(plain: String, purpose: String): String? {
        if (plain.isEmpty()) return ""
        val aead = aead ?: return null
        return try {
            val cipherText = aead.encrypt(plain.toByteArray(Charsets.UTF_8), aad(purpose))
            PREFIX + Base64.encodeToString(cipherText, Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }

    fun decrypt(encoded: String, purpose: String): String? {
        if (encoded.isEmpty()) return ""
        if (!encoded.startsWith(PREFIX)) return decryptLegacy(encoded)
        val aead = aead ?: return null
        return try {
            val cipherText = Base64.decode(encoded.substring(PREFIX.length), Base64.NO_WRAP)
            String(aead.decrypt(cipherText, aad(purpose)), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    private fun createAead(): Aead? = try {
        // 装配 AEAD 原语；重复调用是幂等的。
        AeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(appContext, KEYSET_NAME, KEYSET_PREFS)
            .withKeyTemplate(KeyTemplates.get(KEY_TEMPLATE))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
            // 1.24 起 `getPrimitive(Class)` 已弃用，要显式带上注册表配置
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    } catch (e: Exception) {
        null
    }

    /**
     * AAD 把密文和字段绑在一起：把 token 的密文原样挪到 apiKey 的位置会解不开，
     * 而不是悄悄把两个值换错。
     */
    private fun aad(purpose: String): ByteArray = "$AAD_PREFIX$purpose".toByteArray(Charsets.UTF_8)

    private fun decryptLegacy(encoded: String): String? {
        val plain = LegacyCipher.decrypt(encoded) ?: return null
        upgradedFromLegacy = true
        return plain
    }

    companion object {
        private const val KEYSET_NAME = "assay_secrets_keyset"
        private const val KEYSET_PREFS = "assay_keyset"
        private const val KEY_TEMPLATE = "AES256_GCM"
        private const val MASTER_KEY_URI = "android-keystore://assay.secrets.master.v1"
        private const val PREFIX = "t1:"
        private const val AAD_PREFIX = "assay.settings.v1/"
    }
}

/**
 * 旧版手写实现：直接用 Android Keystore 里的 AES-256-GCM 密钥加密，密文为 base64(iv + ciphertext)。
 * 只为升级时解出历史数据，等存量用户都写过一次设置后可以整段删掉。
 */
private object LegacyCipher {

    fun decrypt(encoded: String): String? = try {
        val raw = Base64.decode(encoded, Base64.NO_WRAP)
        if (raw.size <= IV_LENGTH) {
            null
        } else {
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            val key = (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            if (key == null) {
                null
            } else {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    key,
                    GCMParameterSpec(128, raw.copyOfRange(0, IV_LENGTH))
                )
                String(cipher.doFinal(raw.copyOfRange(IV_LENGTH, raw.size)), Charsets.UTF_8)
            }
        }
    } catch (e: Exception) {
        null
    }

    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "assay.secrets.v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH = 12
}
