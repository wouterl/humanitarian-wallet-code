package test.oram.recursive;

import javacard.framework.*;
import javacardx.apdu.ExtendedLength;


/**
 * Tha main protocol applet. In short, a request comes in and first hits
 * {@link ProtocolApplet#process(APDU)}, which parses the instruction byte and dispatch
 * the processing to corresponding components.
 */
public class ProtocolApplet extends Applet implements ExtendedLength {
  public static boolean SKIP_PROCESSING = false;

  /**
   * Gets called when the applet is loaded ("installed") to the card.
   * It in turn initialises the components that underlies the normal functioning
   * of other features.
   * <p/>
   * The installation parameters supplied here are simply ignored.
   */
  public static void install (byte[] b_array, short b_offset, byte b_length) {
    KeyStore.initialise ();
    MainORAM.initialise ();
    Helper.initialise ();
    NaiveORAM.initialise ();
    MathHelper.initialise ();
    Pedersen.initialise ();
    PedersenProtocol.initialise ();
    new ProtocolApplet (b_array, b_offset, b_length).register ();
  }

  public ProtocolApplet (byte[] buffer, short offset, byte length) {
    super ();
    Errno.clearLastError ();
  }

  /**
   * The first entry point when the card receives an instruction. It inspects the INS
   * byte in the APDU and then hand over the control to the corresponding component.
   *
   * @param apdu request APDU
   */
  public void process (APDU apdu) {
    if (this.selectingApplet ()) return;

    byte[] apduBuffer = apdu.getBuffer ();

    // check the CLS byte
    byte cls = apduBuffer[ISO7816.OFFSET_CLA];
    if (cls != CardInstructions.APP_CLASS) ISOException.throwIt (ISO7816.SW_CLA_NOT_SUPPORTED);

    // parse the INS byte and determine to whom to handle over control
    byte ins = apduBuffer[ISO7816.OFFSET_INS];
    switch (ins) {
      case CardInstructions.INS_GET_LAST_ERROR:
        getLastError (apdu);
        break;
      case CardInstructions.INS_LOAD_KEY:
        loadKey (apdu);
        break;
      case CardInstructions.INS_DUMP_KEY:
        dumpKey (apdu);
        break;
      case CardInstructions.INS_LOAD_ARR:
      case CardInstructions.INS_DUMP_ARR:
        ManagedArray.process (apdu);
        break;
      case CardInstructions.INS_ORAM_LOAD_HOUSEHOLD_ID:
        MainORAM.loadHouseholdId (apdu);
        break;
      case CardInstructions.INS_ORAM_INSPECT_BUCKET:
        MainORAM.processInspectBucket (apdu);
        break;
      case CardInstructions.INS_NAIVE_ORAM_LOAD_HOUSEHOLD_ID:
        NaiveORAM.loadHouseholdId (apdu);
        break;
      case CardInstructions.INS_NAIVE_ORAM_PROCESS_CHUNK:
        NaiveORAM.processChunk (apdu);
        break;
      case CardInstructions.INS_NAIVE_ORAM_SET_CAPACITY:
        NaiveORAM.setCapacity (apdu);
        break;
      case CardInstructions.INS_INIT_TRANSIENT_ARR:
        ManagedArray.initialise ();
        break;
      case CardInstructions.INS_ORAM_SET_TREE_DEPTH:
        IndexORAMWrapper.setTreeDepth (apdu);
        break;
      case CardInstructions.INS_DISABLE_PROCESSING:
        disableProcessing (apdu);
        break;
      case CardInstructions.INS_GET_PEDERSEN_GENERATOR:
        PedersenProtocol.process (apdu);
        break;
      case CardInstructions.INS_LOAD_PEDERSEN_PARAMETERS:
        Pedersen.loadParameters (apdu);
        break;
      default:
        Errno.setAndThrow (Errno.ERR_UNKNOWN_INS, ISO7816.SW_INS_NOT_SUPPORTED);
    }

    // Get the CLA; mask out the logical-channel info.
    //apduBuffer[ISO7816.OFFSET_CLA] = (byte) (apduBuffer[ISO7816.OFFSET_CLA] & (byte) 0xFC);
  }

  /**
   * Get the last error and return it to the host.
   *
   * @param apdu request APDU
   */
  private void getLastError (APDU apdu) {
    short error = Errno.getLastError ();
    byte[] buf = apdu.getBuffer ();
    buf[0] = (byte) ((error & (short) 0xFF00) >> 8);
    buf[1] = (byte) (error & (short) 0x00FF);
    apdu.setOutgoingAndSend ((short) 0, (short) 2);
  }

  /**
   * Copy the key to a transient managed array.
   *
   * @param apdu       request APDU
   * @param arrayIndex managed array index
   * @param keyLen     length of the key in bytes
   */
  private void copyKeyToTransientMemory (APDU apdu, short arrayIndex, short keyLen) {
    short len = apdu.setIncomingAndReceive ();
    if (len != keyLen)
      Errno.setAndThrow (Errno.ERR_KEY_LENGTH_WRONG, ISO7816.SW_WRONG_LENGTH);
    Util.arrayCopyNonAtomic (apdu.getBuffer (), ISO7816.OFFSET_CDATA,
        ManagedArray.getRaw (arrayIndex), (short) 0, keyLen);
  }

  /**
   * Load a key. In short, this parses the key type from P1 byte, copies the key into
   * a temporary transient managed array, and calls corresponding functions in
   * {@link KeyStore} to initialise these keys.
   *
   * @param apdu request APDU
   */
  private void loadKey (APDU apdu) {
    byte[] buf = apdu.getBuffer ();
    byte p1 = buf[ISO7816.OFFSET_P1];
    short len = 0;
    short totalRead = 0;
    switch (p1) {
      case KeyStore.T_PUBLIC:
        len = apdu.setIncomingAndReceive ();
        byte[] tPkBuffer = JCSystem.makeTransientByteArray ((short) 128, JCSystem.CLEAR_ON_RESET);

        // this loop copies all bytes from the APDU since the specification
        // does not guarantee that all request bytes are immediately and simultaneously
        // available in the APDU object
        while (len > 0) {
          Util.arrayCopyNonAtomic (buf, ISO7816.OFFSET_CDATA, tPkBuffer, totalRead, len);
          totalRead += len;
          len = apdu.receiveBytes (ISO7816.OFFSET_CDATA);
        }

        if (totalRead != 65) Errno.setAndThrow (Errno.ERR_KEY_LENGTH_WRONG, ISO7816.SW_WRONG_LENGTH);

        KeyStore.loadTPublicKey (tPkBuffer);
        break;
      case KeyStore.T_PRIVATE:
        byte[] tSkBuffer = JCSystem.makeTransientByteArray ((short) 64, JCSystem.CLEAR_ON_RESET);

        try {
          len = apdu.setIncomingAndReceive ();
          while (len > 0) {
            Util.arrayCopyNonAtomic (apdu.getBuffer (), apdu.getOffsetCdata (), tSkBuffer, totalRead, len);
            totalRead += len;
            len = apdu.receiveBytes (ISO7816.OFFSET_CDATA);
          }
        } catch (Exception e) {
          ISOException.throwIt (ISO7816.SW_WRONG_LENGTH);
        }

        // validate key length
        if (totalRead != 32) Errno.setAndThrow (Errno.ERR_KEY_LENGTH_WRONG, ISO7816.SW_WRONG_LENGTH);

        KeyStore.loadTPrivateKey (tSkBuffer);
        break;
      case KeyStore.ORAM_KEY:
        // use managed transient array
        if (!SKIP_PROCESSING) copyKeyToTransientMemory (apdu, (short) 1, (short) 16);
        KeyStore.loadORAMKey ((short) 1);
        break;
      case KeyStore.ORAM_HMAC_KEY:
        if (!SKIP_PROCESSING) copyKeyToTransientMemory (apdu, (short) 1, (short) 32);
        KeyStore.loadORAMSignatureKey ((short) 1);
        break;
      case KeyStore.RS_PUBLIC:
        len = apdu.setIncomingAndReceive ();
        if (len != 32) Errno.setAndThrow (Errno.ERR_KEY_LENGTH_WRONG, ISO7816.SW_WRONG_LENGTH);
        Util.arrayCopy (apdu.getBuffer (), apdu.getOffsetCdata (), KeyStore.RSPublicKey, (short) 0, (short) 32);
        break;
      case KeyStore.RS_PRIVATE:
        len = apdu.setIncomingAndReceive ();
        if (len != 32) Errno.setAndThrow (Errno.ERR_KEY_LENGTH_WRONG, ISO7816.SW_WRONG_LENGTH);
        Util.arrayCopy (apdu.getBuffer (), apdu.getOffsetCdata (), KeyStore.RSPrivateKey, (short) 0, (short) 32);
        break;
      default:
        Errno.setAndThrow (Errno.ERR_UNKNOWN_DUMP_TARGET, ISO7816.SW_INCORRECT_P1P2);
        break;
    }
  }

  /**
   * Dump the raw content of a key from the card. Not all keys are available to be dumped.
   * Also, in reality, this would be akin to a debugging interface, meaning that it should
   * be disabled after the card enters production stage (either by issuing a specific
   * instruction or by setting GP phase).
   *
   * @param apdu request APDU
   */
  private void dumpKey (APDU apdu) {
    if (SKIP_PROCESSING) return;

    byte[] buf = apdu.getBuffer ();
    byte p1 = buf[ISO7816.OFFSET_P1];
    switch (p1) {
      case KeyStore.RS_PUBLIC:
        Util.arrayCopy (KeyStore.RSPublicKey, (short) 0, buf, (short) 0, (short) 32);
        apdu.setOutgoingAndSend ((short) 0, (short) 32);
        break;
      case KeyStore.RS_PRIVATE:
        Util.arrayCopy (KeyStore.RSPrivateKey, (short) 0, buf, (short) 0, (short) 32);
        apdu.setOutgoingAndSend ((short) 0, (short) 32);
        break;
      default:
        Errno.setAndThrow (Errno.ERR_UNKNOWN_DUMP_TARGET, ISO7816.SW_INCORRECT_P1P2);
        break;
    }
  }

  /**
   * Set the {@link ProtocolApplet#SKIP_PROCESSING} flag.
   * When true, both ORAM protocols skip all but the bare necessary
   * processing such that the protocol can complete correctly.
   *
   * @param apdu request APDU
   */
  private static void disableProcessing (APDU apdu) {
    byte[] buffer = apdu.getBuffer ();
    SKIP_PROCESSING = buffer[ISO7816.OFFSET_P1] == (byte) 1;
  }
}
