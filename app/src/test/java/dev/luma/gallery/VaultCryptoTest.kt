package dev.luma.gallery

import com.google.crypto.tink.*
import com.google.crypto.tink.streamingaead.PredefinedStreamingAeadParameters
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import javax.crypto.BadPaddingException
import org.junit.Assert.*
import org.junit.Test

class VaultCryptoTest {
    @Test fun wrappersRejectDifferentPinAndDifferentPurpose() {
        val salt = ByteArray(16) { it.toByte() }
        val key = deriveVaultKey("109876",salt)
        val raw = ByteArray(64) { it.toByte() }
        val encrypted = sealVault(key,"pin",raw)
        assertFalse(encrypted.contentEquals(sealVault(key,"pin",raw)))
        assertArrayEquals(raw,openVault(key,"pin",encrypted))
        assertThrows(BadPaddingException::class.java) { openVault(key,"recovery",encrypted) }
        assertThrows(BadPaddingException::class.java) { openVault(deriveVaultKey("109877",salt),"pin",encrypted) }
        encrypted[20] = (encrypted[20].toInt() xor 1).toByte()
        assertThrows(BadPaddingException::class.java) { openVault(key,"pin",encrypted) }
    }

    @Test fun authenticatedStreamingSupportsSeekingAndRejectsModification() {
        StreamingAeadConfig.register()
        val handle = KeysetHandle.generateNew(PredefinedStreamingAeadParameters.AES256_GCM_HKDF_1MB)
        val raw = TinkProtoKeysetFormat.serializeKeyset(handle,InsecureSecretKeyAccess.get())
        val cipher = vaultPrimitive(raw)
        val ad = "Luma/1/test/media".toByteArray()
        val source = kotlin.random.Random(19).nextBytes(2549000)
        val bytes = ByteArrayOutputStream()
        cipher.newEncryptingStream(bytes,ad).use { it.write(source) }
        val encrypted = bytes.toByteArray()
        assertFalse(source.contentEquals(encrypted))
        fun read(data: ByteArray,context: ByteArray) =
            cipher.newDecryptingStream(data.inputStream(),context).use { it.readBytes() }
        assertArrayEquals(source,read(encrypted,ad))
        val temp = File.createTempFile("luma-test-",".tmp")
        try {
            temp.writeBytes(encrypted)
            cipher.newSeekableDecryptingChannel(temp.inputStream().channel,ad).use { reader ->
                for (p in listOf(2400000,1030000,0)) {
                    reader.position(p.toLong())
                    val data = ByteBuffer.allocate(96000)
                    while (data.hasRemaining()) assertTrue(reader.read(data)>0)
                    assertArrayEquals(source.copyOfRange(p,p+data.capacity()),data.array())
                }
            }
        } finally { temp.delete() }
        assertTrue(runCatching { read(encrypted,"different file".toByteArray()) }.isFailure)
        assertTrue(runCatching { read(encrypted.copyOf(encrypted.size-1),ad) }.isFailure)
        encrypted[1200000] = (encrypted[1200000].toInt() xor 1).toByte()
        assertTrue(runCatching { read(encrypted,ad) }.isFailure)
    }
}
