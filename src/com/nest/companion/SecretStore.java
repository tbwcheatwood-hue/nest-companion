package com.nest.companion;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import java.nio.charset.StandardCharsets;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
final class SecretStore {
 private static final String ALIAS="nest-provider-keys-v1";
 private static javax.crypto.SecretKey key() throws Exception { KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);if(!store.containsAlias(ALIAS)){KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());gen.generateKey();}return (javax.crypto.SecretKey)store.getKey(ALIAS,null); }
 static void save(SharedPreferences prefs,String name,String value) throws Exception { if(value.isEmpty()){prefs.edit().remove(name).apply();return;}Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());byte[] iv=c.getIV(),b=c.doFinal(value.getBytes(StandardCharsets.UTF_8));prefs.edit().putString(name,Base64.encodeToString(iv,Base64.NO_WRAP)+":"+Base64.encodeToString(b,Base64.NO_WRAP)).apply(); }
 static String load(SharedPreferences prefs,String name) throws Exception {String s=prefs.getString(name,"");if(s.isEmpty())return "";String[] a=s.split(":",2);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(a[0],Base64.NO_WRAP)));return new String(c.doFinal(Base64.decode(a[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);}
}
