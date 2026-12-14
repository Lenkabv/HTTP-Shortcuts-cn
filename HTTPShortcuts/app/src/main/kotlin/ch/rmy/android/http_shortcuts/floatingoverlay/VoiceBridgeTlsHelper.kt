package ch.rmy.android.http_shortcuts.floatingoverlay

import android.annotation.SuppressLint
import android.net.http.SslCertificate
import android.os.Build
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

object VoiceBridgeTlsHelper {

    data class PinnedSslConfig(
        val sslSocketFactory: SSLSocketFactory,
        val hostnameVerifier: HostnameVerifier,
    )

    fun computeCertSha256Hex(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256")
            .digest(cert.encoded)
            .joinToString("") { "%02X".format(Locale.US, it) }

    fun extractX509Certificate(sslCert: SslCertificate?): X509Certificate? {
        if (sslCert == null) {
            return null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            sslCert.x509Certificate?.let { return it }
        }
        val bundle = SslCertificate.saveState(sslCert)
        val encoded = bundle.getByteArray("x509-certificate") ?: return null
        return try {
            CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(encoded)) as? X509Certificate
        } catch (_: Exception) {
            null
        }
    }

    fun matchesPinnedFingerprint(sslCert: SslCertificate?, expectedHex: String): Boolean {
        val expectedBytes = FloatingOverlayUtils.hexToBytes(expectedHex) ?: return false
        val x509 = extractX509Certificate(sslCert) ?: return false
        return try {
            val actualBytes = MessageDigest.getInstance("SHA-256").digest(x509.encoded)
            MessageDigest.isEqual(actualBytes, expectedBytes)
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("CustomX509TrustManager")
    fun createPinnedSslConfig(expectedHex: String): PinnedSslConfig? {
        val expectedBytes = FloatingOverlayUtils.hexToBytes(expectedHex) ?: return null

        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            }

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                val leaf = chain.firstOrNull()
                    ?: throw CertificateException("No certificate presented by peer")
                val actualBytes = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
                if (!MessageDigest.isEqual(actualBytes, expectedBytes)) {
                    throw CertificateException("Server certificate SHA-256 does not match pinned fingerprint")
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustManager), null)
        }

        val hostnameVerifier = HostnameVerifier { _, session ->
            val leaf = try {
                session.peerCertificates.firstOrNull() as? X509Certificate
            } catch (_: Exception) {
                null
            } ?: return@HostnameVerifier false
            try {
                val actualBytes = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
                MessageDigest.isEqual(actualBytes, expectedBytes)
            } catch (_: Exception) {
                false
            }
        }

        return PinnedSslConfig(
            sslSocketFactory = sslContext.socketFactory,
            hostnameVerifier = hostnameVerifier,
        )
    }
}
