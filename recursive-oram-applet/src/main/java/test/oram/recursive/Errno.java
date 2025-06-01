package test.oram.recursive;

import javacard.framework.ISOException;

/**
 * Definition of error codes specific to this applet.
 * Upon failure of an instruction, the host can issue a
 * {@link CardInstructions#INS_GET_LAST_ERROR} to try getting
 * the last error recorded by {@link Errno#setAndThrow(short, short)}.
 *
 * @see ISOException
 */
public class Errno {
  // known errors
  public static final short ERR_NO_ERROR = 0x0000;
  public static final short ERR_UNKNOWN_INS = 0x0001;
  public static final short ERR_INTEGER_OVERFLOW = 0x001F;
  public static final short ERR_KEY_LENGTH_WRONG = 0x001C;
  public static final short ERR_UNKNOWN_DUMP_TARGET = 0x100A;
  public static final short ERR_BAD_T_KEYPAIR = 0x100B;
  public static final short ERR_KEYSTORE_INIT_FAILED = 0x200A;

  public static final short ERR_INVALID_ORAM_IN_ARRAY = 0x3001;
  public static final short ERR_INVALID_ORAM_HOUSEHOLD_INDEX = 0x3002;
  public static final short ERR_ORAM_ALGO_FAILED = 0x3003;
  public static final short ERR_ORAM_WRONG_PHASE = 0x3004;
  public static final short ERR_ORAM_BUCKET_FULL = 0x3005;
  public static final short ERR_ORAM_UNSUPPORTED_TREE_DEPTH = 0x3006;

  public static final short ERR_ARR_UNKNOWN_INDEX = 0x4001;

  public static final short ERR_ARR_GENERIC = 0x4002;
  public static final short ERR_ARR_UNKNOWN_INS = 0x4003;

  public static final short ERR_INDEX_ORAM_ILLEGAL_STATE = 0x5001;
  public static final short ERR_INDEX_ORAM_WRONG_ORAM_TARGET = 0x5002;

  public static final short ERR_NAIVE_ORAM_CAPACITY_OVERFLOW = 0x6001;
  public static final short ERR_ARR_NOT_ENOUGH_TRANSIENT_MEMORY = 0x4004;

  public static final short ERR_INDEX_ORAM_NO_HIT = 0x5003;
  public static final short ERR_ENVELOPE_GEN_FAILURE = 0x7001;
  public static final short ERR_UNKNOWN_PEDERSEN_ARGUMENT = 0x7002;

  // tracks the last error set
  private static short _lastError = 0x00;

  /**
   * Clear the last error recorded.
   */
  public static void clearLastError () {
    _lastError = ERR_NO_ERROR;
  }

  /**
   * Set the last error. In most cases, you should use {@link Errno#setAndThrow(short, short)}.
   *
   * @param error error code
   */
  public static void setLastError (short error) {
    _lastError = error;
  }

  /**
   * Get the last error.
   *
   * @return the last error, or {@link Errno#ERR_NO_ERROR} if not set.
   */
  public static short getLastError () {
    return Errno._lastError;
  }

  /**
   * Set the last error and then throw an {@link ISOException} with given
   * ISO error code as defined in {@link javacard.framework.ISO7816}, causing
   * a failure of processing on host side.
   *
   * @param error    error code
   * @param isoError ISO7816 error code
   */
  public static void setAndThrow (short error, short isoError) {
    _lastError = error;
    ISOException.throwIt (isoError);
  }
}
