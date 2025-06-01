package test.oram.recursive;

import javacard.framework.*;

public class PedersenProtocol {
  public static void initialise () {
  }

  public static short computeEnvelope (short balance, short counter, short householdId, short randomValue) {
    // array 2 and 4 are used for storing bucket/chunk and their encryption/decryption form
    // so we assemble the data in 1 and store the final result in 3

    try {
      // compute the commitment
      short salt = Helper.nextRandomShort ();
      byte[] arr = ManagedArray.getRaw ((short) 3);
      short len = Pedersen.computeCommitment (Helper.THREE, balance, salt);
      Helper.putShort (arr, len, salt);
      len += 2;  // salt is a short so 2 bytes

      // do HMAC over household ID and counter
      byte[] scratchArr = ManagedArray.getRaw ((short) 1);
      Util.arrayFillNonAtomic (scratchArr, (short) 0, (short) 32, (byte) 0);
      Helper.putShort (scratchArr, Helper.ZERO, householdId);
      Helper.putShort (scratchArr, Helper.TWO, counter);
      len += KeyStore.generateHMAC (scratchArr, Helper.ZERO, (short) 32, arr, len);

      // copy the random value to 3, so we have commitment, hmac and random value
      Helper.putShort (arr, len, randomValue);
      len += 2;

      // then we sign arr 3
      short signLen = KeyStore.sign (arr, Helper.ZERO, len, scratchArr, Helper.ZERO);
      Util.arrayCopyNonAtomic (scratchArr, Helper.ZERO, arr, len, signLen);
      len += signLen;

      return len;
    } catch (Exception e) {
      Errno.setAndThrow (Errno.ERR_ENVELOPE_GEN_FAILURE, ISO7816.SW_UNKNOWN);

      // not reached but to make compiler happy
      return Helper.ZERO;
    }
  }

  public static void getGenerator (APDU apdu) {
    // data is always returned in array 4
    // P1 indicates which generator is requested
    // P2 indicates whether compression is requested
    byte which = apdu.getBuffer ()[ISO7816.OFFSET_P1];
    boolean compressed = apdu.getBuffer ()[ISO7816.OFFSET_P2] == (byte) 1;

    short len;
    if (which == 0)
      len = PedersenEC.G.encode (ManagedArray.getRaw ((short) 4), (short) 0, compressed);
    else
      len = PedersenEC.H.encode (ManagedArray.getRaw ((short) 4), (short) 0, compressed);

    Helper.putShort (apdu.getBuffer (), (short) 0, len);
    apdu.setOutgoingAndSend ((short) 0, (short) 2);
  }

  public static void process (APDU apdu) {
    // check APDU instruction byte
    byte ins = apdu.getBuffer ()[ISO7816.OFFSET_INS];

    switch (ins) {
      case CardInstructions.INS_GET_PEDERSEN_GENERATOR:
        getGenerator (apdu);
        break;
      default:
        Errno.setAndThrow (Errno.ERR_UNKNOWN_INS, ISO7816.SW_INS_NOT_SUPPORTED);
    }
  }
}
