package test.oram.bench;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.security.AESKey;
import javacard.security.KeyBuilder;
import javacardx.apdu.ExtendedLength;
import javacardx.crypto.Cipher;

public class BenchmarkApplet extends Applet implements ExtendedLength {
  public static void install (byte[] b_array, short b_offset, byte b_length) {
    BenchmarkApplet applet = new BenchmarkApplet (b_array, b_offset, b_length);
    applet.register ();
  }

  public BenchmarkApplet (byte[] buffer, short offset, byte length) {
    super ();
  }

  private boolean inited = false;

  public void process (APDU apdu) {
    if (this.selectingApplet ()) return;

    if (!inited) {
      initKey ();
      inited = true;
    }
    runBenchmark ();
  }

  public AESKey aesKey;
  public byte[] aesKeyBuf = new byte[32];
  public byte[] transientArray = new byte[256];
  public byte[] transientOutArray = new byte[256];
  public Cipher aesCipher;

  public void initKey () {
//    transientArray = JCSystem.makeTransientByteArray ((short) 256, JCSystem.CLEAR_ON_DESELECT);
//    transientOutArray = JCSystem.makeTransientByteArray ((short) 256, JCSystem.CLEAR_ON_DESELECT);

    aesKey = (AESKey) KeyBuilder.buildKey (KeyBuilder.TYPE_AES, KeyBuilder.LENGTH_AES_128, false);
    aesKey.setKey (aesKeyBuf, (short) 16);
    aesCipher = Cipher.getInstance (Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
    aesCipher.init (aesKey, Cipher.MODE_ENCRYPT);
  }

  public void runBenchmark () {
    // do a full 4096 block in one call
    for (short i = 0; i < 4096; i += 256)
      aesCipher.doFinal (transientArray, (short) 0, (short) 256, transientOutArray, (short) 0);
  }
}
