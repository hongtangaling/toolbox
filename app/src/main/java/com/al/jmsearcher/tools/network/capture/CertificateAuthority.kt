package com.al.jmsearcher.tools.network.capture

import android.content.Context
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.ConcurrentHashMap

/**
 * 应用内自签 CA：生成根证书与按域名签发的临时证书。
 *
 * 私钥只保存在应用私有目录，不落公共存储。根证书需要用户通过 Root
 * 安装到系统证书库，目标 App 才会信任中间人证书。
 */
internal class CertificateAuthority(context: Context) {

    private val dir = File(context.filesDir, "mitm").apply { mkdirs() }
    private val caKeyFile = File(dir, "ca-key.pk8")
    private val caCertFile = File(dir, "ca-cert.der")

    private val leafCache = ConcurrentHashMap<String, LeafCertificate>()
    private val lock = Any()

    @Volatile
    private var cached: Pair<PrivateKey, X509Certificate>? = null

    fun caPem(): String = buildString {
        appendLine("-----BEGIN CERTIFICATE-----")
        val encoded = android.util.Base64.encodeToString(
            caCertificate().encoded,
            android.util.Base64.NO_WRAP,
        )
        encoded.chunked(64).forEach { appendLine(it) }
        appendLine("-----END CERTIFICATE-----")
    }

    /** Android 系统证书库使用的 subject_hash_old 文件名。 */
    fun caFileName(): String {
        val digest = MessageDigest.getInstance("MD5")
            .digest(caCertificate().subjectX500Principal.encoded)
        val hash = (digest[0].toInt() and 0xFF) or
            ((digest[1].toInt() and 0xFF) shl 8) or
            ((digest[2].toInt() and 0xFF) shl 16) or
            ((digest[3].toInt() and 0xFF) shl 24)
        return "%08x.0".format(hash)
    }

    fun leafFor(host: String): LeafCertificate {
        // 证书按域名缓存；域名数量过多时整体清空，避免长期运行时无限增长。
        if (leafCache.size > MAX_LEAF_CACHE) leafCache.clear()
        return leafCache.getOrPut(host) { generateLeaf(host) }
    }

    private fun caCertificate(): X509Certificate = ensureLoaded().second

    private fun caPrivateKey(): PrivateKey = ensureLoaded().first

    private fun ensureLoaded(): Pair<PrivateKey, X509Certificate> {
        cached?.let { return it }
        synchronized(lock) {
            cached?.let { return it }
            val pair = if (caKeyFile.exists() && caCertFile.exists()) {
                runCatching { readCa() }.getOrElse { generateCa() }
            } else {
                generateCa()
            }
            if (!caKeyFile.exists() || !caCertFile.exists()) {
                caKeyFile.writeBytes(pair.first.encoded)
                caCertFile.writeBytes(pair.second.encoded)
            }
            cached = pair
            return pair
        }
    }

    private fun readCa(): Pair<PrivateKey, X509Certificate> {
        val key = KeyFactory.getInstance("RSA")
            .generatePrivate(PKCS8EncodedKeySpec(caKeyFile.readBytes()))
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(caCertFile.inputStream()) as X509Certificate
        return key to cert
    }

    private fun generateCa(): Pair<PrivateKey, X509Certificate> {
        val keyPair = newKeyPair()
        val subject = X500Name("CN=JM Searcher MITM CA, O=JM Searcher, C=CN")
        val builder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger(64, SecureRandom()),
            notBefore(),
            notAfter(),
            subject,
            keyPair.public,
        )
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(true))
        builder.addExtension(
            Extension.keyUsage,
            true,
            KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign),
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))
        return keyPair.private to cert
    }

    private fun generateLeaf(host: String): LeafCertificate {
        val keyPair = newKeyPair()
        val issuer = X500Name.getInstance(caCertificate().subjectX500Principal.encoded)
        val builder = JcaX509v3CertificateBuilder(
            issuer,
            BigInteger(64, SecureRandom()),
            notBefore(),
            // Chrome/Chromium 拒收有效期超过 398 天的叶子证书
            // （ERR_CERT_VALIDITY_TOO_LONG，net_error -213）。
            Date(System.currentTimeMillis() + LEAF_VALIDITY_DAYS * DAY_MILLIS),
            X500Name("CN=$host"),
            keyPair.public,
        )
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(false))
        builder.addExtension(
            Extension.keyUsage,
            true,
            KeyUsage(KeyUsage.digitalSignature or KeyUsage.keyEncipherment),
        )
        builder.addExtension(
            Extension.subjectAlternativeName,
            false,
            GeneralNames(GeneralName(GeneralName.dNSName, host)),
        )
        builder.addExtension(
            Extension.extendedKeyUsage,
            false,
            ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth),
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(caPrivateKey())
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))
        return LeafCertificate(keyPair.private, cert)
    }

    private fun newKeyPair() = KeyPairGenerator.getInstance("RSA").apply {
        initialize(KEY_SIZE)
    }.generateKeyPair()

    private fun notBefore() = Date(System.currentTimeMillis() - DAY_MILLIS)

    private fun notAfter() = Date(System.currentTimeMillis() + VALIDITY_DAYS * DAY_MILLIS)

    data class LeafCertificate(val key: PrivateKey, val certificate: X509Certificate)

    companion object {
        private const val KEY_SIZE = 2048
        private const val MAX_LEAF_CACHE = 256
        private const val DAY_MILLIS = 24L * 60 * 60 * 1000
        private const val VALIDITY_DAYS = 3650L

        /** 叶子证书有效期；必须小于 Chrome 的 398 天上限。 */
        private const val LEAF_VALIDITY_DAYS = 365L
    }
}