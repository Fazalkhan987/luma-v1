package dev.luma.gallery

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import com.google.crypto.tink.*
import com.google.crypto.tink.streamingaead.PredefinedStreamingAeadParameters
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Locale
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object VaultRules {
    val questions = listOf(
        "What was the name of your first school?",
        "What nickname did you have as a child?",
        "What is a place you remember from childhood?",
        "What was the name of your first pet?",
        "Which book do you remember most from school?",
        "What was the first concert you attended?",
        "What was the name of a childhood friend?",
        "What meal reminds you of home?"
    )
    fun validPin(pin: String) = pin.length in 6..12 && pin.all { it in '0'..'9' }
    fun normalized(answers: List<String>) = answers.map {
        Normalizer.normalize(it,Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT).replace(Regex("\\s+")," ")
    }
    fun recovery(answers: List<String>): String {
        val parts = normalized(answers)
        require(parts.size == 3)
        return parts.joinToString("") { "${it.length}:$it" }
    }
    fun delayMillis(failures: Int) = if (failures < 5) 0L else minOf(3_600_000L,30_000L shl (failures-5).coerceAtMost(7))
}

internal class VaultMessage(message: String) : Exception(message)

// The vault key has two independent wrappers. The Keystore envelope also protects
// the salts, question IDs and attempt counter against offline guessing from files.
internal class VaultCredentials(private val root: File, private val alias: String) {
    private val header = AtomicFile(File(root,"access"))
    private val random = SecureRandom()
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(create: Boolean = false): SecretKey {
        (store.getKey(alias,null) as? SecretKey)?.let { return it }
        check(create) { "Device key unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    private fun wrap(domain: String,secret: String,raw: ByteArray): String {
        val salt = ByteArray(16).also(random::nextBytes)
        return Base64.encodeToString(salt+sealVault(deriveVaultKey(secret,salt),domain,raw),Base64.NO_WRAP)
    }
    private fun load() = JSONObject(String(openVault(key(),"Luma access v1",header.readFully()),Charsets.UTF_8))
    private fun write(record: JSONObject,create: Boolean = false) {
        val data = sealVault(key(create),"Luma access v1",record.toString().toByteArray())
        val out = header.startWrite()
        try {
            out.write(data)
            header.finishWrite(out)
        } catch (e: Exception) {
            header.failWrite(out)
            throw e
        }
        check(load().toString() == record.toString())
    }

    fun questions(): List<Int>? = synchronized(monitor) {
        if (!header.baseFile.exists() && !File(root,"access.bak").exists()) {
            check(root.listFiles().orEmpty().none { it.isDirectory && !it.name.startsWith(".") })
            return@synchronized null
        }
        val array = load().getJSONArray("questions")
        List(3) { array.getInt(it) }
    }

    fun create(pin: String,ids: List<Int>,answers: List<String>): StreamingAead = synchronized(monitor) {
        require(questions() == null && VaultRules.validPin(pin))
        require(ids.size == 3 && ids.distinct().size == 3 && ids.all { it in VaultRules.questions.indices })
        val normalized = VaultRules.normalized(answers)
        require(normalized.distinct().size == 3 && normalized.all { it.length >= 4 })
        root.mkdirs()
        StreamingAeadConfig.register()
        val handle = KeysetHandle.generateNew(PredefinedStreamingAeadParameters.AES256_GCM_HKDF_1MB)
        val raw = TinkProtoKeysetFormat.serializeKeyset(handle,InsecureSecretKeyAccess.get())
        try {
            val cipher = vaultPrimitive(raw)
            write(JSONObject().put("questions",JSONArray(ids)).put("pin",wrap("pin",pin,raw))
                .put("recovery",wrap("recovery",VaultRules.recovery(answers),raw)),true)
            cipher
        } finally { raw.fill(0) }
    }

    fun unlock(pin: String,answers: List<String>? = null,newPin: String? = null): StreamingAead = synchronized(monitor) {
        if (answers != null) require(newPin != null)
        if (newPin != null) require(VaultRules.validPin(newPin))
        val record = load()
        val wait = record.optLong("until")-System.currentTimeMillis()
        if (wait > 0) throw VaultMessage("Try again in ${(wait+999)/1000} seconds.")
        val domain = if (answers == null) "pin" else "recovery"
        val secret = if (answers == null) pin else VaultRules.recovery(answers)
        val data = Base64.decode(record.getString(domain),Base64.NO_WRAP)
        val candidate = deriveVaultKey(secret,data.copyOfRange(0,16))
        val raw = try {
            openVault(candidate,domain,data.copyOfRange(16,data.size))
        } catch (_: BadPaddingException) {
            val failures = record.optInt("failures")+1
            val delay = VaultRules.delayMillis(failures)
            write(record.put("failures",failures).put("until",System.currentTimeMillis()+delay))
            throw VaultMessage(if (delay > 0) "Too many attempts. Try again in ${delay/1000} seconds."
                else if (answers == null) "Incorrect PIN." else "The recovery answers did not match.")
        }
        try {
            val cipher = vaultPrimitive(raw)
            if (newPin != null) record.put("pin",wrap("pin",newPin,raw))
            if (newPin != null || record.has("failures")) {
                record.remove("failures")
                record.remove("until")
                write(record)
            }
            cipher
        } finally { raw.fill(0) }
    }

    private companion object { val monitor = Any() }
}

internal fun sealVault(key: SecretKey,domain: String,plain: ByteArray): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE,key)
    cipher.updateAAD(domain.toByteArray())
    check(cipher.iv.size == 12)
    return cipher.iv+cipher.doFinal(plain)
}
internal fun openVault(key: SecretKey,domain: String,ciphertext: ByteArray): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,ciphertext,0,12))
    cipher.updateAAD(domain.toByteArray())
    return cipher.doFinal(ciphertext,12,ciphertext.size-12)
}
internal fun deriveVaultKey(secret: String,salt: ByteArray): SecretKey {
    val spec = PBEKeySpec(secret.toCharArray(),salt,600_000,256)
    return try {
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        try { SecretKeySpec(raw,"AES") } finally { raw.fill(0) }
    } finally { spec.clearPassword() }
}
internal fun vaultPrimitive(bytes: ByteArray): StreamingAead {
    StreamingAeadConfig.register()
    return TinkProtoKeysetFormat.parseKeyset(bytes,InsecureSecretKeyAccess.get())
        .getPrimitive(RegistryConfiguration.get(),StreamingAead::class.java)
}
