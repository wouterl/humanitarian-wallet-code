package test.oram.recursive;

import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.security.*;
import javacardx.crypto.Cipher;


/**
 * Store and manage the keys on card.
 */
public class KeyStore {
  public final static byte T_PUBLIC = 0x00;
  public final static byte T_PRIVATE = 0x01;
  public final static byte RS_PUBLIC = 0x02;
  public final static byte RS_PRIVATE = 0x03;
  public final static byte PRF = 0x04;
  public final static byte ORAM_KEY = 0x05;
  public final static byte ORAM_HMAC_KEY = 0x06;

  public static byte[] RSPublicKey;
  public static byte[] RSPrivateKey;
  public static AESKey ORAMKey;
  public static Cipher ORAMEncryptCipher;
  public static Cipher ORAMDecryptCipher;

  private static KeyPair _tKeyPair;
  private static Signature _tSignature;

  private static AESKey oramSignatureKey;
  private static Signature oramSigner;
  private static Signature oramVerifier;

  private static AESKey PRFHMACKey;
  private static Signature PRFHMACCipher;

  /**
   * Initialise the cryptographic primitives.
   * Must be called before any key is loaded into the card by issuing
   * {@link CardInstructions#INS_LOAD_KEY}.
   */
  public static void initialise () {
    ORAMKey = (AESKey) KeyBuilder.buildKey (KeyBuilder.TYPE_AES,
        KeyBuilder.LENGTH_AES_128, false);
    ORAMEncryptCipher = Cipher.getInstance (Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
    ORAMDecryptCipher = Cipher.getInstance (Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);

    oramSignatureKey = (AESKey) KeyBuilder.buildKey (KeyBuilder.TYPE_AES,
        KeyBuilder.LENGTH_AES_256, false);
    oramSigner = Signature.getInstance (Signature.ALG_AES_MAC_128_NOPAD, false);
    oramVerifier = Signature.getInstance (Signature.ALG_AES_MAC_128_NOPAD, false);

    PRFHMACKey = (AESKey) KeyBuilder.buildKey (KeyBuilder.TYPE_AES,
        KeyBuilder.LENGTH_AES_256, false);
    PRFHMACCipher = Signature.getInstance (Signature.ALG_AES_MAC_128_NOPAD, false);

    // set up trusted party keys
    // we use a ECDSA signature scheme

    ECPrivateKey sk = (ECPrivateKey) KeyBuilder.buildKey (KeyBuilder.TYPE_EC_FP_PRIVATE, KeyBuilder.LENGTH_EC_FP_256, false);
    ECPublicKey pk = (ECPublicKey) KeyBuilder.buildKey (KeyBuilder.TYPE_EC_FP_PUBLIC, KeyBuilder.LENGTH_EC_FP_256, false);

    SecP256r1.populateDefaultDomainParameters (pk);
    SecP256r1.populateDefaultDomainParameters (sk);

    _tKeyPair = new KeyPair (pk, sk);
    _tSignature = Signature.getInstance (Signature.ALG_ECDSA_SHA_256, true);
  }

  public static void loadTPublicKey (byte[] key) {
    // first 256 bytes of key is modulus and the next 3 is exp
    try {
      ECPublicKey pk = (ECPublicKey) _tKeyPair.getPublic ();
      pk.setW (key, (short) 0, (short) 65);
    } catch (Exception e) {
      Errno.setAndThrow (Errno.ERR_BAD_T_KEYPAIR, ISO7816.SW_DATA_INVALID);
    }
  }

  public static void loadTPrivateKey (byte[] key) {
    try {
      ECPrivateKey sk = (ECPrivateKey) _tKeyPair.getPrivate ();
      sk.setS (key, (short) 0, (short) 32);

      // when private key is loaded, we do a sign and verify to make sure that
      // it matches the public key loaded earlier
      _tSignature.init (sk, Signature.MODE_SIGN);

      byte[] msg = JCSystem.makeTransientByteArray ((short) 32, JCSystem.CLEAR_ON_RESET);
      byte[] sig = JCSystem.makeTransientByteArray ((short) 128, JCSystem.CLEAR_ON_RESET);
      short sigLen = _tSignature.sign (msg, (short) 0, (short) msg.length, sig, (short) 0);

      _tSignature.init (_tKeyPair.getPublic (), Signature.MODE_VERIFY);

      boolean good = _tSignature.verify (msg, (short) 0, (short) msg.length, sig, (short) 0, sigLen);
      if (!good) Errno.setAndThrow (Errno.ERR_BAD_T_KEYPAIR, ISO7816.SW_DATA_INVALID);

      _tSignature.init (sk, Signature.MODE_SIGN);
    } catch (Exception e) {
      if (e instanceof ISOException) throw (ISOException) e;
      Errno.setAndThrow (Errno.ERR_BAD_T_KEYPAIR, ISO7816.SW_DATA_INVALID);
    }
  }

  public static short sign (byte[] source, short sourceOffset, short sourceLen,
                            byte[] target, short targetOffset) {
    return _tSignature.sign (source, sourceOffset, sourceLen, target, targetOffset);
  }

  /**
   * Load a 16-byte key for de/encrypting ORAM data.
   *
   * @param arrayIndex index of the managed array where the key resides
   */
  public static void loadORAMKey (short arrayIndex) {
    ORAMKey.setKey (ManagedArray.getRaw (arrayIndex), (short) 16);
    ORAMEncryptCipher.init (ORAMKey, Cipher.MODE_ENCRYPT);
    ORAMDecryptCipher.init (ORAMKey, Cipher.MODE_DECRYPT);
  }

  /**
   * Load a 32-byte key for signing ORAM data as well as producing the envelope HMAC.
   *
   * @param arrayIndex index of the managed array where the key resides
   */
  public static void loadORAMSignatureKey (short arrayIndex) {
    oramSignatureKey.setKey (ManagedArray.getRaw (arrayIndex), (short) 32);
    oramSigner.init (oramSignatureKey, Signature.MODE_SIGN);
    oramVerifier.init (oramSignatureKey, Signature.MODE_VERIFY);

    // also uses this key for HMAC-SHA256
    PRFHMACKey.setKey (ManagedArray.getRaw (arrayIndex), (short) 32);
    PRFHMACCipher.init (PRFHMACKey, Signature.MODE_SIGN);
  }

  /**
   * Generate an HMAC for given input.
   */
  public static short generateHMAC (byte[] source, short sourceOffset, short sourceLen,
                                    byte[] target, short targetOffset) {
    return PRFHMACCipher.sign (source, sourceOffset, sourceLen, target, targetOffset);
  }

  /**
   * Encrypt a recursive ORAM bucket.
   *
   * @param srcIndex  where the unencrypted ORAM bucket resides
   * @param destIndex where the encrypted ORAM bucket should go
   * @param len       length of the bucket
   */
  public static void ORAMEncrypt (short srcIndex, short destIndex, short len) {
    ORAMEncryptCipher.doFinal (
        ManagedArray.getRaw (srcIndex), (short) 0, len,
        ManagedArray.getRaw (destIndex), (short) 0);
    oramSigner.sign (ManagedArray.getRaw (srcIndex), (short) 0, len,
        ManagedArray.getRaw ((short) 3), (short) 0);
  }

  /**
   * Decrypt a recursive ORAM bucket.
   *
   * @param srcIndex  where the encrypted ORAM bucket resides
   * @param destIndex where the unencrypted ORAM bucket should go
   * @param len       length of the bucket
   */
  public static void ORAMDecrypt (short srcIndex, short destIndex, short len) {
    try {
      ORAMDecryptCipher.doFinal (
          ManagedArray.getRaw (srcIndex), (short) 0, len,
          ManagedArray.getRaw (destIndex), (short) 0);
      oramVerifier.verify (ManagedArray.getRaw (srcIndex), (short) 0, len,
          ManagedArray.getRaw ((short) 3), (short) 0, (short) 16);
    } catch (CryptoException e) {
      Errno.setAndThrow (e.getReason (), ISO7816.SW_DATA_INVALID);
    }
  }

  /**
   * Decrypt a naive ORAM chunk. This method differs from the recursive counterpart
   * {@link KeyStore#ORAMDecrypt(short, short, short)} in that the input to signature
   * is computed continuously until {@link KeyStore#ORAMEncryptNaiveLast(short, short, short)}
   * is called explicitly, at which point the final signature over the entire decrypted
   * data is computed and verified against the one provided.
   *
   * @param srcIndex  where the encrypted ORAM chunk resides
   * @param destIndex where the decrypted ORAM chunk should go
   * @param len       length of the chunk
   */
  public static void ORAMDecryptNaive (short srcIndex, short destIndex, short len) {
    try {
      ORAMDecryptCipher.update (
          ManagedArray.getRaw (srcIndex), (short) 0, len,
          ManagedArray.getRaw (destIndex), (short) 0);
      oramVerifier.update (ManagedArray.getRaw (srcIndex), (short) 0, len);
    } catch (CryptoException e) {
      Errno.setAndThrow (e.getReason (), ISO7816.SW_DATA_INVALID);
    }
  }

  /**
   * Decrypt the last naive ORAM chunk in the entire ORAM array.
   * This will compute the final signature over the entire decrypted
   * data and verify it against the one provided.
   *
   * @param srcIndex  where the encrypted ORAM chunk resides
   * @param destIndex where the unencrypted ORAM chunk should go
   * @param len       length of the chunk
   */
  public static void ORAMDecryptNaiveLast (short srcIndex, short destIndex, short len) {
    ORAMDecrypt (srcIndex, destIndex, len);
  }

  /**
   * Encrypt a naive ORAM chunk. This method differs from the recursive counterpart
   * {@link KeyStore#ORAMEncrypt(short, short, short)} in that the input to signature
   * is computed continuously until {@link KeyStore#ORAMEncryptNaiveLast(short, short, short)}
   * is called explicitly, at which point the final signature over the entire decrypted
   * data is computed and saved in the designated managed array.
   *
   * @param srcIndex  where the plaintext ORAM chunk resides
   * @param destIndex where the encrypted ORAM chunk should go
   * @param len       length of the chunk
   */
  public static void ORAMEncryptNaive (short srcIndex, short destIndex, short len) {
    ORAMEncryptCipher.update (
        ManagedArray.getRaw (srcIndex), (short) 0, len,
        ManagedArray.getRaw (destIndex), (short) 0);
    oramSigner.update (ManagedArray.getRaw (srcIndex), (short) 0, len);
  }

  /**
   * Encrypt the last naive ORAM chunk in the entire ORAM array.
   * This will compute the final signature over the entire plaintext
   * data and save it in the designated managed array.
   *
   * @param srcIndex  where the plaintext ORAM chunk resides
   * @param destIndex where the encrypted ORAM chunk should go
   * @param len       length of the chunk
   */
  public static void ORAMEncryptNaiveLast (short srcIndex, short destIndex, short len) {
    ORAMEncrypt (srcIndex, destIndex, len);
  }
}
