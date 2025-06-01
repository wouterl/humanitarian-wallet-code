package test.oram.recursive;

import javacard.framework.*;

/**
 * Inside the applet, we manage 4 transient arrays, each of
 * {@link ManagedArray#MAX_SUPPORTED_LEN} byte long.
 * <p>
 * They need to be initialised manually by issuing a
 * {@link CardInstructions#INS_INIT_TRANSIENT_ARR}
 * to the card. Failure to do so results in undefined errors
 * in subsequent operations that uses internally any of the managed
 * arrays.
 * <p>
 * All arrays are allocated with option {@link JCSystem#CLEAR_ON_RESET}.
 */
public class ManagedArray {
  private static byte[] arr1;
  private static byte[] arr2;
  private static byte[] arr3;
  private static byte[] arr4;

  /**
   * Get the raw array.
   *
   * @param which index of the requested array
   * @return the raw array
   * @throws ISOException if the given index is invalid
   */
  private static byte[] getArr (short which) {
    switch (which) {
      case 1:
        return arr1;
      case 2:
        return arr2;
      case 3:
        return arr3;
      case 4:
        return arr4;
      default:
        Errno.setAndThrow (Errno.ERR_ARR_UNKNOWN_INDEX, ISO7816.SW_DATA_INVALID);
        return null;
    }
  }

  /**
   * The maximum length of transient array supported by card.
   * This is usually a fairly small number since the managed arrays
   * are allocated from the card's RAM.
   */
  public static final short MAX_SUPPORTED_LEN = 200;

  /**
   * Allocate the arrays. This method should be called only once,
   * but we implemented a simple check against repeated calls just in case.
   */
  public static void initialise () {
    try {
      if (arr1 != null) return;
      arr1 = JCSystem.makeTransientByteArray (MAX_SUPPORTED_LEN, JCSystem.CLEAR_ON_RESET);
      arr2 = JCSystem.makeTransientByteArray (MAX_SUPPORTED_LEN, JCSystem.CLEAR_ON_RESET);
      arr3 = JCSystem.makeTransientByteArray (MAX_SUPPORTED_LEN, JCSystem.CLEAR_ON_RESET);
      arr4 = JCSystem.makeTransientByteArray (MAX_SUPPORTED_LEN, JCSystem.CLEAR_ON_RESET);
    } catch (Exception e) {
      Errno.setAndThrow (Errno.ERR_ARR_NOT_ENOUGH_TRANSIENT_MEMORY, ISO7816.SW_WRONG_DATA);
    }
  }

  /**
   * Copy content to a managed array.
   *
   * @param which      index of the array
   * @param src        data source
   * @param srcOffset  offset in source
   * @param len        length of data to copy into the managed array
   * @param destOffset offset in managed array
   */
  public static void set (short which, byte[] src, short srcOffset, short len, short destOffset) {
    Util.arrayCopyNonAtomic (src, srcOffset, getArr (which), destOffset, len);
  }

  /**
   * Copy content out of a managed array.
   *
   * @param which      array index
   * @param srcOffset  offset in managed array
   * @param len        length of data to copy
   * @param dest       destination to copy the data into
   * @param destOffset offset in destination
   */
  public static void get (short which, short srcOffset, short len, byte[] dest, short destOffset) {
    Util.arrayCopyNonAtomic (getArr (which), srcOffset, dest, destOffset, len);
  }

  /**
   * Clear (aka. zero out) a managed array.
   *
   * @param which array index
   */
  public static void clear (short which) {
    Util.arrayFillNonAtomic (getArr (which), (short) 0, MAX_SUPPORTED_LEN, (byte) 0);
  }

  /**
   * Get a managed array raw.
   *
   * @param which array index
   * @return the underlying array
   */
  public static byte[] getRaw (short which) {
    return getArr (which);
  }

  /**
   * Array-related APDU entry point.
   *
   * @param apdu APDU to process
   */
  public static void process (APDU apdu) {
    try {
      byte[] buf = apdu.getBuffer ();
      byte ins = buf[ISO7816.OFFSET_INS];

      switch (ins) {
        case CardInstructions.INS_LOAD_ARR:
          processLoadAPDU (apdu);
          break;
        case CardInstructions.INS_DUMP_ARR:
          processGetAPDU (apdu);
          break;
        default:
          Errno.setAndThrow (Errno.ERR_ARR_UNKNOWN_INS, ISO7816.SW_INS_NOT_SUPPORTED);
      }
    } catch (Exception e) {
      if (e instanceof ISOException) throw (ISOException) e;
      Errno.setAndThrow (Errno.ERR_ARR_GENERIC, ISO7816.SW_WRONG_DATA);
    }
  }

  public static void processLoadAPDU (APDU apdu) {
    // command format is as follows:
    // CLA := predefined
    // INS := load_arr
    // p1 := arr_index
    // p2 := clear?
    // data[0] := offset

    byte[] buf = apdu.getBuffer ();
    apdu.setIncomingAndReceive ();

    byte arrId = buf[ISO7816.OFFSET_P1];
    byte clearFlag = buf[ISO7816.OFFSET_P2];
    short destOffset = Util.makeShort (buf[ISO7816.OFFSET_CDATA], buf[ISO7816.OFFSET_CDATA + 1]);
    short srcOffset = (short) ((short) ISO7816.OFFSET_CDATA + 2);
    short dataLen = (short) (apdu.getIncomingLength () - (short) 2);

    if (ProtocolApplet.SKIP_PROCESSING) return;

    if (clearFlag != 0) clear (arrId);
    set (arrId, buf, srcOffset, dataLen, destOffset);
  }

  public static void processGetAPDU (APDU apdu) {
    // command format is as follows:
    // CLA := predefined
    // INS := get_arr
    // p1 := arr_index
    // p2 := length
    // data[0-1] := (short) offset

    byte[] buf = apdu.getBuffer ();

    byte arrId = buf[ISO7816.OFFSET_P1];
    if (arrId < 1 || arrId > 4)
      Errno.setAndThrow (Errno.ERR_ARR_UNKNOWN_INDEX, ISO7816.SW_INCORRECT_P1P2);
    byte[] target = getArr (arrId);

    short length = Util.makeShort ((byte) 0, buf[ISO7816.OFFSET_P2]);
    short offset = Util.makeShort (buf[ISO7816.OFFSET_CDATA], buf[ISO7816.OFFSET_CDATA + 1]);

    apdu.setOutgoing ();
    apdu.setOutgoingLength (length);
    if (!ProtocolApplet.SKIP_PROCESSING) get (arrId, offset, length, buf, ISO7816.OFFSET_CDATA);
    apdu.sendBytes (ISO7816.OFFSET_CDATA, (short) length);
  }
}
