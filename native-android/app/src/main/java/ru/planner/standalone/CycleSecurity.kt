package ru.planner.standalone
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

internal class CycleSecurity(context: Context) {
    private val prefs = context.getSharedPreferences("cycle_security", Context.MODE_PRIVATE)
    private val alias = "planner_cycle_pin_v1"
    val configured get() = prefs.contains("verifier")
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(!configured)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY).setDigests(KeyProperties.DIGEST_SHA256).build())
        }.generateKey()
    }
    private fun verifier(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 600000, 256)
        val derived = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
        return try { Mac.getInstance("HmacSHA256").apply { init(key()) }.doFinal(derived) } finally { derived.fill(0) }
    }
    private fun encode(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun decode(s: String) = Base64.decode(s, Base64.NO_WRAP)
    @Synchronized fun setup(pin: String) {
        require(!configured && pin.length in 6..12 && pin.all { it in '0'..'9' })
        val salt = ByteArray(32).also { SecureRandom().nextBytes(it) }
        check(prefs.edit().putString("salt", encode(salt)).putString("verifier", encode(verifier(pin, salt))).commit())
    }
    fun remainingSeconds() = ((prefs.getLong("until", 0L) - System.currentTimeMillis()).coerceAtLeast(0L) + 999) / 1000
    @Synchronized fun verify(pin: String): Boolean {
        if (!configured || remainingSeconds() > 0) return false
        val valid = MessageDigest.isEqual(decode(requireNotNull(prefs.getString("verifier", null))), verifier(pin, decode(requireNotNull(prefs.getString("salt", null)))))
        val attempts = if (valid) 0 else prefs.getInt("attempts", 0) + 1
        val wait = if (attempts >= 5) 30L * (1L shl (attempts - 5).coerceIn(0, 7)) else 0L
        check(prefs.edit().putInt("attempts", attempts).putLong("until", if (wait == 0L) 0L else System.currentTimeMillis() + wait * 1000).commit())
        return valid
    }
    @Synchronized fun changePin(old: String, replacement: String): Boolean {
        require(replacement.length in 6..12 && replacement.all { it in '0'..'9' })
        if (!verify(old)) return false
        val salt=ByteArray(32).also { SecureRandom().nextBytes(it) }
        check(prefs.edit().putString("salt",encode(salt)).putString("verifier",encode(verifier(replacement,salt))).putInt("attempts",0).putLong("until",0).commit())
        return true
    }
    @Synchronized fun resetPinAndData(pin:String, clearData:()->Unit):Boolean {
        if (!verify(pin)) return false
        clearData()
        check(prefs.edit().clear().commit())
        return true
    }
}
