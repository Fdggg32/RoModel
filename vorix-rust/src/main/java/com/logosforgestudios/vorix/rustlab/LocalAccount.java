package com.logosforgestudios.vorix.rustlab;

import android.content.SharedPreferences;
import android.util.Base64;
import java.security.*;
import java.util.Arrays;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** One offline profile, owned by this device. Guest and owner share the
 * device's project folder. This is not a remote identity or an encrypted vault. */
final class LocalAccount {
    private final SharedPreferences prefs;
    LocalAccount(SharedPreferences p) { prefs=p; }
    boolean exists(){return prefs.contains("owner.verifier");}
    private static byte[] derive(char[] password, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec=new PBEKeySpec(password,salt,600000,256);
        try {return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}
        finally {spec.clearPassword();}
    }
    boolean apply(String email, char[] pass, boolean create, boolean reset) throws GeneralSecurityException {
        try {
            if (create || reset) {
                if (create==exists()) return false;
                byte[] salt=new byte[16];
                new SecureRandom().nextBytes(salt);
                byte[] key=derive(pass,salt);
                try {
                    return prefs.edit().putString("owner.email",email)
                        .putString("owner.salt",Base64.encodeToString(salt,Base64.NO_WRAP))
                        .putString("owner.verifier",Base64.encodeToString(key,Base64.NO_WRAP)).commit();
                } finally {Arrays.fill(key,(byte)0);}
            }
            if (!exists()) return false;
            byte[] key=derive(pass,Base64.decode(prefs.getString("owner.salt",""),Base64.DEFAULT));
            try {
                return MessageDigest.isEqual(key,Base64.decode(prefs.getString("owner.verifier",""),Base64.DEFAULT))
                    && email.equalsIgnoreCase(prefs.getString("owner.email",""));
            } finally {Arrays.fill(key,(byte)0);}
        } finally {Arrays.fill(pass,'\0');}
    }
}
