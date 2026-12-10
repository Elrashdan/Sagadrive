package dev.drivebridge.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class OwnCertificateTest {
    @Test fun ownCertificateIsAValidSelfSignedPairTheLoaderAccepts() {
        val pem = OwnCertificate.generate()
        val cert = AaIdentity.parseCertificates(pem.certificate).single()
        val key = AaIdentity.parsePrivateKey(pem.privateKey)
        AaIdentity.requireMatchingPair(cert, key) // throws if the key is not the certificate's
        cert.verify(cert.publicKey) // self-signed signature is correct
        cert.checkValidity(Date())
        assertEquals(3, cert.version)
        assertEquals("SHA256withRSA", cert.sigAlgName)
        assertTrue(cert.subjectX500Principal.name, cert.subjectX500Principal.name.contains("CN=Dashvia"))
        assertEquals(cert.subjectX500Principal, cert.issuerX500Principal)
    }

    @Test fun everyCertificateIsNew() {
        val a = AaIdentity.parseCertificates(OwnCertificate.generate().certificate).single()
        val b = AaIdentity.parseCertificates(OwnCertificate.generate().certificate).single()
        assertTrue(a.serialNumber != b.serialNumber && a.publicKey != b.publicKey)
    }
}
