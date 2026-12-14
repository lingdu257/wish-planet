package top.jianpushibie.wishplanet

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Deployment address is configured by the developer, not by players.
internal const val API_ROOT = "https://jianpushibie.top/wish/api"

internal data class LocalAccount(
    val phone:String, val nickname:String, val secret:String,
    val admin:Boolean=false, val enrolled:Boolean=false, val auto:Boolean=true
) {
    val identity get() = if(admin) secret else "player:$phone"
}
internal fun newDeviceSecret():String {
    val bytes=ByteArray(32)
    SecureRandom().nextBytes(bytes)
    return "dev_"+Base64.encodeToString(bytes,Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
}
internal fun normalizePhone(value:String):String {
    val p=value.trim().replace(" ","").replace("-","")
    return if(p.matches(Regex("1[3-9][0-9]{9}"))) "+86$p" else p
}
internal fun validPhone(value:String)=normalizePhone(value).matches(Regex("[+][1-9][0-9]{7,14}"))

/** Encrypted app-private registration state. Device credential never comes from a phone number. */
internal class AccountVault(context:Context) {
    private val prefs=context.getSharedPreferences("wish_account_v1",Context.MODE_PRIVATE)
    private val alias="wish_planet_account_key_v1"
    private fun key():SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing=store.getKey(alias,null)
        if(existing!=null) return existing as SecretKey
        val generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }
    fun read():LocalAccount? {
        val raw=prefs.getString("record",null)?:return null
        val j=JSONObject(raw)
        val iv=Base64.decode(j.getString("iv"),Base64.DEFAULT)
        val encrypted=Base64.decode(j.getString("data"),Base64.DEFAULT)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,iv))
        val data=JSONObject(String(cipher.doFinal(encrypted),Charsets.UTF_8))
        return LocalAccount(data.getString("phone"),data.getString("nickname"),data.getString("secret"),
            data.getBoolean("admin"),data.getBoolean("enrolled"),data.getBoolean("auto"))
    }
    fun save(account:LocalAccount) {
        val data=JSONObject().put("phone",account.phone).put("nickname",account.nickname)
            .put("secret",account.secret).put("admin",account.admin).put("enrolled",account.enrolled).put("auto",account.auto)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        val raw=JSONObject().put("iv",Base64.encodeToString(cipher.iv,Base64.NO_WRAP))
            .put("data",Base64.encodeToString(cipher.doFinal(data.toString().toByteArray(Charsets.UTF_8)),Base64.NO_WRAP))
        check(prefs.edit().putString("record",raw.toString()).commit())
    }
    fun clearAdmin() {
        check(read()?.admin==true)
        check(prefs.edit().remove("record").commit())
    }
}
