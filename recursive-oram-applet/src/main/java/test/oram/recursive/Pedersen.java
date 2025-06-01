package test.oram.recursive;

import javacard.framework.APDU;
import javacard.framework.ISO7816;

public class Pedersen {
  public static Math.BigNat G;
  public static Math.BigNat H;
  public static Math.BigNat Q;

  public static Math.BigNat m;
  public static Math.BigNat s;

  public static void initialise () {
    G = MathHelper.makeBigNat ((short) 48);
    H = MathHelper.makeBigNat ((short) 48);
    Q = MathHelper.makeBigNat ((short) 48);

    m = MathHelper.makeBigNat ((short) 2);
    s = MathHelper.makeBigNat ((short) 2);
  }

  public static void loadParameters (APDU apdu) {
    // P1 byte indicates which parameter
    // P2 byte indicates parameter length
    byte[] cmd = apdu.getBuffer ();
    byte p1 = cmd[ISO7816.OFFSET_P1];
    byte p2 = cmd[ISO7816.OFFSET_P2];

    byte[] sourceArr = ManagedArray.getRaw (Helper.ONE);
    switch (p1) {
      case (byte) 0x01:
        // load into G
        MathHelper.loadBigNat (G, sourceArr, Helper.ZERO, p2);
        break;
      case (byte) 0x02:
        // load into H
        MathHelper.loadBigNat (H, sourceArr, Helper.ZERO, p2);
        break;
      case (byte) 0x03:
        // load into Q
        MathHelper.loadBigNat (Q, sourceArr, Helper.ZERO, p2);
        break;
      default:
        Errno.setAndThrow (Errno.ERR_UNKNOWN_PEDERSEN_ARGUMENT, ISO7816.SW_WRONG_P1P2);
    }
  }

  public static short computeCommitment(short i, short message, short salt) {
    m.setValue (message);
    s.setValue (salt);

    G.modExp (m, Q);
    H.modExp (s, Q);
    G.modMult (H, Q);

    return G.copyToByteArray (ManagedArray.getRaw (i), Helper.ZERO);
  }
}
