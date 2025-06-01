package test.oram.recursive;

import javacard.framework.APDU;
import javacard.framework.ISO7816;
import javacard.framework.JCSystem;

import java.util.Random;

/**
 * Implements a naive ORAM protocol. As described before, this is essentially
 * just a big fat chunky encrypted and authenticated array to which only the card
 * ("the client") has the key. Upon each transaction, the card traverses through
 * the array by requesting the host to send chunks of the array at increasing
 * offsets. The card then decrypts the chunk, inspects and updates if necessary,
 * re-encrypts the data, and finally sends it back to the server for storage.
 */
public class NaiveORAM {
  public static final short DUMMY_BLOCK_ID = 0;

  // block and chunk sizes
  public static final short BLOCK_BYTE_SIZE = (short) 4;
  public static final short CHUNK_BYTE_SIZE = 128;
  public static final short CHUNK_BLOCK_COUNT = CHUNK_BYTE_SIZE / BLOCK_BYTE_SIZE;

  // the index used for storing chunk
  public static final byte CHUNK_BUFFER_ARRAY_INDEX = 2;

  // the absolute maximum capacity, bounded by what is representable with 16 bits
  public static final short MAX_CAPACITY = (short) 65535;

  // tracks where we are now inside the array
  private static JCInteger _currentBlockCount;
  private static JCInteger _chunkBlockCount;

  // household ID
  private static short _householdId = 0;

  // storage of the balance diff for this transaction
  private static short _balanceDiff = 0;

  // storage of the updated balance and counter for computing envelope
  private static short _updatedBalance = 0;
  private static short _updatedCounter = 0;
  private static short _randomValue = 0;

  // big integer for storing and comparing capacities
  // because JavaCard (and Java/JVM) does not support native unsigned short
  // to achieve capacity over 2^15-1, we either do some bit hack ourselves
  // or we use a tried-and-tested "big" integer wrapper
  private static JCInteger _maxCapacity;
  private static JCInteger _capacity;

  /**
   * Allocate and initialise the internal states.
   * This should be called only once.
   */
  public static void initialise () {
    _currentBlockCount = JCInteger.createInstance (JCSystem.MEMORY_TYPE_PERSISTENT);
    _chunkBlockCount = JCInteger.createInstance (JCSystem.MEMORY_TYPE_PERSISTENT);
    _chunkBlockCount.assignUnsigned (CHUNK_BLOCK_COUNT);
    _capacity = JCInteger.createInstance (JCSystem.MEMORY_TYPE_PERSISTENT);
    _capacity.assign ((short) 0, MAX_CAPACITY);
    _maxCapacity = JCInteger.createInstance (JCSystem.MEMORY_TYPE_PERSISTENT);
    _maxCapacity.assign ((short) 0, MAX_CAPACITY);
  }

  /**
   * Set the capacity of the ORAM array. The card must know beforehand the correct
   * capacity, because it's the card that controls which blocks/chunks it wants the
   * server to send it.
   *
   * @param apdu request APDU
   */
  public static void setCapacity (APDU apdu) {
    // syntax:
    // p1, p2 = RFU
    // data[0-1] = capacity
    byte[] apduBuffer = apdu.getBuffer ();
    short newCapacity = Helper.getShort (apduBuffer, ISO7816.OFFSET_CDATA);
    _currentBlockCount.assignSigned ((short) 0);
    _capacity.assign ((short) 0, newCapacity);
    if (_capacity.compareTo (_maxCapacity) > 0)
      Errno.setAndThrow (Errno.ERR_NAIVE_ORAM_CAPACITY_OVERFLOW, ISO7816.SW_WRONG_DATA);
  }

  /**
   * Load the household ID for this card.
   * This ID is not shared with the recursive tree ORAM.
   *
   * @param apdu request APDU
   */
  public static void loadHouseholdId (APDU apdu) {
    // syntax:
    // cla, ins = DEFAULT, NAIVE_ORAM_LOAD_HOUSEHOLD_ID
    // p1, p2 = RFU
    // data[0-1] = household ID
    byte[] buffer = apdu.getBuffer ();
    _householdId = Helper.getShort (buffer, ISO7816.OFFSET_CDATA);
  }

  /**
   * Process a single chunk. This is the basic step for naive ORAM protocol.
   * <p></p>
   * A chunk consists of several blocks as controlled by {@link NaiveORAM#CHUNK_BLOCK_COUNT}.
   * The rule of thumb is that the result chunk size {@link NaiveORAM#CHUNK_BYTE_SIZE} should
   * not exceed that supported by the managed arrays, because that's where the chunks will be
   * stored for processing.
   * <p>
   * Inside this function, the card basically decrypts the chunk, iterate through the blocks
   * and update the balance when it sees the household block, and then re-encrypts the chunk.
   *
   * @param apdu request APDU
   */
  public static void processChunk (APDU apdu) {
    // syntax:
    // cla, ins = DEFAULT, NAIVE_ORAM_PROCESS_CHUNK
    // p1 = reset?
    // p2 = RFU
    // data[0-1] = price
    // chunk buffer = chunk data
    // return syntax:
    // sw = 9000
    // data[0-1] next chunk offset, 0xFFFF = stop
    // data[2-3] next chunk len, 0xFFFF = stop

    byte[] apduBuffer = apdu.getBuffer ();

    // validate P1
    byte p1 = apduBuffer[ISO7816.OFFSET_P1];
    if (p1 != 0) {
      _currentBlockCount.assignUnsigned ((short) 0);
      _balanceDiff = Helper.getShort (apduBuffer, ISO7816.OFFSET_CDATA);
      _randomValue = Helper.getShort (apduBuffer, (short) (ISO7816.OFFSET_CDATA + Helper.TWO));
    }

    // get the chunk buffer and advance the block counter
    byte[] chunkBuffer = ManagedArray.getRaw (CHUNK_BUFFER_ARRAY_INDEX);
    _currentBlockCount.add (_chunkBlockCount);

    // decrypt the chunk and scan through it
    if (!ProtocolApplet.SKIP_PROCESSING) {
      if (_currentBlockCount.compareTo (_capacity) >= 0)
        KeyStore.ORAMDecryptNaiveLast ((short) CHUNK_BUFFER_ARRAY_INDEX, (short) 4, CHUNK_BYTE_SIZE);
      else KeyStore.ORAMDecryptNaive ((short) CHUNK_BUFFER_ARRAY_INDEX, (short) 4, CHUNK_BYTE_SIZE);

      for (short base = 0; base < CHUNK_BYTE_SIZE; base += BLOCK_BYTE_SIZE) {
        short householdId = Helper.getHouseholdId (chunkBuffer, base);
        if (householdId != _householdId) continue;

        // if there is, we update the value
        // balance += diff
        // counter += 1
        short balance = Helper.getShort (chunkBuffer, (short) (base + 4));
        short counter = Helper.getShort (chunkBuffer, (short) (base + 6));
        _updatedBalance = (short) (balance + _balanceDiff);
        _updatedCounter = (short) (counter + 1);
        Helper.putShort (chunkBuffer, (short) (base + 4), _updatedBalance);
        Helper.putShort (chunkBuffer, (short) (base + 6), _updatedCounter);
        break;
      }
    }

    // compute next chunk offset
    if (_currentBlockCount.compareTo (_capacity) >= 0) {
      if (!ProtocolApplet.SKIP_PROCESSING)
        KeyStore.ORAMEncryptNaiveLast (CHUNK_BUFFER_ARRAY_INDEX, (short) 4, CHUNK_BYTE_SIZE);
      Helper.putShort (apduBuffer, (short) 0, (short) 0xFFFF);
      Helper.putShort (apduBuffer, (short) 2, (short) 0x0001);

      // end of processing, compute the envelope
      short len = PedersenProtocol.computeEnvelope (_updatedBalance, _updatedCounter, _householdId, _randomValue);
      Helper.putShort (apduBuffer, Helper.FOUR, len);
    } else {
      if (!ProtocolApplet.SKIP_PROCESSING)
        KeyStore.ORAMEncryptNaive (CHUNK_BUFFER_ARRAY_INDEX, (short) 4, CHUNK_BYTE_SIZE);
      Helper.putShort (apduBuffer, (short) 0, _currentBlockCount.getLow ());
      Helper.putShort (apduBuffer, (short) 2, CHUNK_BLOCK_COUNT);
    }

    // send response back to host
    apdu.setOutgoing ();
    apdu.setOutgoingLength ((short) 6);
    apdu.sendBytes ((short) 0, (short) 6);
  }
}
