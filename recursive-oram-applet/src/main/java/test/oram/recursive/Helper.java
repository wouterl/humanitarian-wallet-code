package test.oram.recursive;

import javacard.framework.APDU;
import javacard.framework.Util;
import javacard.security.RandomData;


/**
 * A collection of helper methods.
 */
public class Helper {
  public static final short ZERO = (short) 0;
  public static final short ONE = (short) 1;
  public static final short TWO = (short) 2;
  public static final short THREE = (short) 3;
  public static final short FOUR = (short) 4;
  public static final short FIVE = (short) 5;

  private static RandomData _randSource;
  private static RandomData _secureRandomSource;
  private static final byte[] _randShortBuffer = new byte[2];

  /**
   * Initialise the random number generators.
   */
  public static void initialise () {
    _randSource = RandomData.getInstance (RandomData.ALG_PSEUDO_RANDOM);
    _secureRandomSource = RandomData.getInstance (RandomData.ALG_SECURE_RANDOM);
  }

  /**
   * Get a short from the supplied byte stream.
   *
   * @param src    source byte stream
   * @param offset offset of the 2-byte sequence to parse the short from
   * @return the short parsed from the 2 bytes {@code src[offset, offset+1]}
   */
  public static short getShort (byte[] src, short offset) {
    return Util.makeShort (src[offset], src[(short) (offset + 1)]);
  }

  /**
   * Dump a short to the supplied byte stream.
   *
   * @param dest   destination byte stream
   * @param offset offset in the byte stream where the 2-bytes from the short will be dumped
   * @param value  the short to dump
   */
  public static void putShort (byte[] dest, short offset, short value) {
    Util.setShort (dest, offset, value);
  }

  /**
   * Generate a pseudorandom short.
   *
   * @return a pseudorandom short
   */
  public static short nextRandomShort () {
    _randSource.generateData (_randShortBuffer, (short) 0, (short) 2);
    return (short) (getShort (_randShortBuffer, (short) 0) % (short) 32767);
  }

  /**
   * Generate a pseudorandom byte.
   *
   * @return a pseudorandom byte
   */
  public static byte nextRandomByte () {
    _randSource.generateData (_randShortBuffer, (short) 0, (short) 1);
    return _randShortBuffer[0];
  }

  /**
   * Generate a secure pseudorandom byte.
   *
   * @return a secure pseudorandom byte
   */
  public static byte nextSecureRandomByte () {
    _secureRandomSource.generateData (_randShortBuffer, (short) 0, (short) 1);
    return _randShortBuffer[0];
  }

  /**
   * Get the household ID from an ORAM block.
   * This method can only be used with recursive tree ORAM protocol.
   *
   * @param bucketBuf   ORAM bucket
   * @param blockOffset offset of the block inside the bucket
   * @return the household ID
   */
  public static short getHouseholdId (byte[] bucketBuf, short blockOffset) {
    return getShort (bucketBuf, blockOffset);
  }

  /**
   * Get the path from an ORAM block.
   * This method can only be used with recursive tree ORAM protocol.
   *
   * @param bucketBuf   ORAM bucket
   * @param blockOffset offset of the block inside the bucket
   * @return the path
   */
  public static short getPath (byte[] bucketBuf, short blockOffset) {
    return getShort (bucketBuf, (short) (blockOffset + 2));
  }

  /**
   * Zero-fill an array.
   *
   * @param array array to fill with zero
   */
  public static void clearArray (byte[] array) {
    Util.arrayFillNonAtomic (array, (short) 0, (short) array.length, (byte) 0);
  }

  /**
   * Check if the n-th LSB bit in a path is 1.
   *
   * @param value the path
   * @param n     which bit to examine
   * @return if the bit is 1
   */
  public static boolean nthBitIsOne (short value, short n) {
    // left is 1
    // also, we define the LSB as the lower level (e.g. 0) and MSB as the higher level (e.g. 15)
    return (short) ((short) (value >> (short) (MainORAM.TREE_DEPTH - 1 - n)) & (short) 0x1) > 0;
  }

  /**
   * Send the APDU response to an {@link CardInstructions#INS_ORAM_INSPECT_BUCKET}
   * instruction.
   *
   * @param apdu          the APDU over which we will send the response, should also be the one
   *                      from which we received the instruction
   * @param updated       whether the bucket has been updated by the card
   * @param bufferArrayId in which array the updated bucket resides
   * @param nextLevel     the level of the next bucket the host should send
   * @param nextBucketId  the id inside the level of the next bucket the host should send
   * @param forIndexORAM  whether the host should send the next bucket from the index tree
   * @param envelopeLen   envelope length in bytes
   */
  public static void sendUpdateBucketResponse (
      APDU apdu,
      boolean updated, byte bufferArrayId,
      short nextLevel, short nextBucketId,
      boolean forIndexORAM, short envelopeLen) {
    // assumption: updated bucket content is in bucket buffer
    // the host keeps track of which bucket this is, and should then
    // read the data from the bucket
    // syntax:
    // sw := 9000
    // byte[0] = (bool) current bucket updated
    // byte[1] = (bool) current bucket buffer's array id
    // byte[2-3] = (short) next level, 0xFFFF -> no more
    // byte[4-5] = (short) next bucket id, 0xFFFF -> no more
    // byte[6] = main or index ORAM
    byte[] buf = apdu.getBuffer ();
    apdu.setOutgoing ();

    buf[0] = (byte) (updated ? 1 : 0);
    buf[1] = bufferArrayId;

    Helper.putShort (buf, (short) 2, nextLevel);
    Helper.putShort (buf, (short) 4, nextBucketId);

    buf[6] = (byte) (forIndexORAM ? 1 : 0);

    Helper.putShort (buf, (short) 7, envelopeLen);

    apdu.setOutgoingLength ((short) 9);
    apdu.sendBytes ((short) 0, (short) 9);
  }

  /**
   * Compatibility shorthand.
   *
   * @see Helper#sendUpdateBucketResponse(APDU, boolean, byte, short, short, boolean, short)
   */
  public static void sendUpdateBucketResponse (
      APDU apdu,
      boolean updated, byte bufferArrayId,
      short nextLevel, short nextBucketId,
      boolean forIndexORAMn) {
    Helper.sendUpdateBucketResponse (apdu, updated, bufferArrayId, nextLevel, nextBucketId, forIndexORAMn, Helper.ZERO);
  }
}
