package com.example.crypto

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic session engine for Fam Sound Tracker:
 * - Ephemeral P-256 (secp256r1) ECDH key agreement
 * - HKDF-SHA256 binding ECDH shared secret + 6-digit pairing code + session salt
 * - HMAC-SHA256 mutual key confirmation
 * - AES-256-GCM authenticated encryption with 24-byte header as AAD
 */
class PacketCryptoSession(
    val sessionKey: SecretKey
) {
    fun encrypt(
        direction: Byte,
        packetType: Byte,
        sequence: Long,
        epoch: Short,
        aadHeader: ByteArray,
        plaintext: ByteArray
    ): ByteArray {
        val nonce = buildNonce(direction, packetType, sequence, epoch)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, sessionKey, GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(aadHeader)
        return cipher.doFinal(plaintext)
    }

    fun decrypt(
        direction: Byte,
        packetType: Byte,
        sequence: Long,
        epoch: Short,
        aadHeader: ByteArray,
        ciphertextWithTag: ByteArray
    ): ByteArray {
        val nonce = buildNonce(direction, packetType, sequence, epoch)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, sessionKey, GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(aadHeader)
        return cipher.doFinal(ciphertextWithTag)
    }

    fun computeAuthTag(label: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(sessionKey)
        return mac.doFinal(label.toByteArray(Charsets.UTF_8))
    }

    fun verifyAuthTag(label: String, remoteTag: ByteArray): Boolean {
        val expected = computeAuthTag(label)
        return MessageDigest.isEqual(expected, remoteTag)
    }

    companion object {
        const val DIR_DESKTOP_TO_ANDROID: Byte = 0x01
        const val DIR_ANDROID_TO_DESKTOP: Byte = 0x02
        private const val GCM_TAG_BITS = 128
        private val HKDF_INFO = "FamSoundTracker-v1-AES256GCM".toByteArray(Charsets.UTF_8)

        fun generateEphemeralKeyPair(): KeyPair {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
            return kpg.generateKeyPair()
        }

        fun decodePeerPublicKey(x509Bytes: ByteArray): PublicKey {
            val kf = KeyFactory.getInstance("EC")
            return kf.generatePublic(X509EncodedKeySpec(x509Bytes))
        }

        fun deriveSession(
            localKeyPair: KeyPair,
            peerPublicKeyBytes: ByteArray,
            pairingCode: String,
            salt: ByteArray
        ): PacketCryptoSession {
            val peerKey = decodePeerPublicKey(peerPublicKeyBytes)
            val keyAgreement = KeyAgreement.getInstance("ECDH")
            keyAgreement.init(localKeyPair.private)
            keyAgreement.doPhase(peerKey, true)
            val ecdhSecret = keyAgreement.generateSecret()

            val codeBytes = pairingCode.trim().toByteArray(Charsets.UTF_8)
            val ikm = ByteArray(ecdhSecret.size + codeBytes.size)
            System.arraycopy(ecdhSecret, 0, ikm, 0, ecdhSecret.size)
            System.arraycopy(codeBytes, 0, ikm, ecdhSecret.size, codeBytes.size)

            val derivedKeyBytes = hkdfSha256(ikm = ikm, salt = salt, info = HKDF_INFO, length = 32)
            ecdhSecret.fill(0)
            ikm.fill(0)

            return PacketCryptoSession(SecretKeySpec(derivedKeyBytes, "AES"))
        }

        fun hkdfSha256(
            ikm: ByteArray,
            salt: ByteArray,
            info: ByteArray,
            length: Int
        ): ByteArray {
            val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
            val extractMac = Mac.getInstance("HmacSHA256")
            extractMac.init(SecretKeySpec(effectiveSalt, "HmacSHA256"))
            val prk = extractMac.doFinal(ikm)

            val expandMac = Mac.getInstance("HmacSHA256")
            expandMac.init(SecretKeySpec(prk, "HmacSHA256"))

            val result = ByteArray(length)
            var t = ByteArray(0)
            var offset = 0
            var counter = 1
            while (offset < length) {
                expandMac.reset()
                expandMac.update(t)
                expandMac.update(info)
                expandMac.update(counter.toByte())
                t = expandMac.doFinal()
                val copyLen = minOf(t.size, length - offset)
                System.arraycopy(t, 0, result, offset, copyLen)
                offset += copyLen
                counter++
            }
            return result
        }

        fun buildNonce(
            direction: Byte,
            packetType: Byte,
            sequence: Long,
            epoch: Short
        ): ByteArray {
            val buf = ByteBuffer.allocate(12)
            buf.put(direction)
            buf.put(packetType)
            buf.putLong(sequence)
            buf.putShort(epoch)
            return buf.array()
        }
    }
}
