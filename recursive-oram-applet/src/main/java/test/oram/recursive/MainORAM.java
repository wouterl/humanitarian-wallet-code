package test.oram.recursive;

import javacard.framework.APDU;
import javacard.framework.ISO7816;
import javacard.framework.JCSystem;
import javacard.framework.Util;

/**
 * The recursive ORAM protocol operates by organising the blocks into a tree of buckets.
 * Each household is associated with a path in the tree (from root to a leave),
 * and is guaranteed to be somewhere on this path. Upon each access of the block,
 * the block associated with the household is assigned a new random path and
 * injected back to the root. Finally, after each traversal, an eviction phase
 * takes place, where 2 blocks from each bucket are delegated to lower level buckets.
 * <p></p>
 * In addition, we use a separate index tree, which in itself is also an ORAM tree,
 * to store the association of a household ID and its path. This is necessary for multiple
 * client cases where new paths are continuously given to households in the main tree,
 * thus must be stored safely on the server side.
 */
public class MainORAM {
  /**
   * A full transaction composes of multiple phases. We start from
   * {@link SessionState#IDLE_COMPLETED}, moving first to
   * {@link SessionState#WAIT_FOR_INDEX}, waiting for the index tree
   * to finish lookup and inform us of where the block is in the main tree.
   * Then, we proceed to find the block ({@link SessionState#READ}) and
   * to inject the block back to root ({@link SessionState#WRITE}).
   * Afterwards, we start evicting. For each bucket, we do three steps:
   * first we remove the victims from the bucket ({@link SessionState#EVICT_STEM}),
   * then we insert them to the two children of the bucket
   * ({@link SessionState#EVICT_LEFT} and {@link SessionState#EVICT_RIGHT}).
   * We repeat the process until we reach the bottom of the tree.
   */
  private static class SessionState {
    public static final byte READ = 0x00;
    public static final byte WRITE = 0x01;
    public static final byte EVICT_STEM = 0x02;
    public static final byte EVICT_LEFT = 0x03;
    public static final byte EVICT_RIGHT = 0x04;
    public static final byte IDLE_COMPLETED = 0x05;
    public static final byte WAIT_FOR_INDEX = 0x07;
  }

  // a dummy block is a placeholder block containing no information whatsoever
  public static final short DUMMY_BLOCK_ID = 0;

  // bucket and block sizes
  public static final short BLOCK_BYTE_SIZE = (short) 8;
  public static final short BLOCK_PER_BUCKET = (short) 4;
  public static final short BUCKET_BYTE_SIZE = BLOCK_BYTE_SIZE * BLOCK_PER_BUCKET;

  // designated managed array index
  public static final byte BUCKET_BUFFER_ARRAY_INDEX = 2;

  // depth of the tree
  public static byte TREE_DEPTH = 16;

  // how many victims to evict from each bucket
  public static final byte EVICT_RATE = 2;

  // household ID and the path found from the index tree
  private static short _householdId = -1;
  private static short _path = 0;

  // big integer to compute the household balance
  private static short _balanceDiff = 0;
  private static short _updatedBalance = 0;
  private static short _updatedCounter = 0;
  private static short _randomValue = 0;

  // tracks where we are in the tree
  private static byte _currentLevel = -1;
  private static short _currentIndex = -1;

  // tracks our state
  private static byte _currentState = SessionState.READ;

  // tracks the victims we selected from a bucket
  private static final short[] _evictVictims = new short[EVICT_RATE];

  // tracks which victim we are processing now
  private static short _evictVictimCount = 0;
  private static byte _evictVictimPos = 0;

  // tracks the victims' households
  private static short _evictLeftHouseholdId = 0;
  private static short _evictRightHouseholdId = 0;

  // tracks the victims' block data
  private static final byte[] _evictLeftBlock = new byte[BLOCK_BYTE_SIZE];
  private static final byte[] _evictRightBlock = new byte[BLOCK_BYTE_SIZE];

  /**
   * Initialises the internal states. Should be called only once.
   */
  public static void initialise () {
  }

  /**
   * Get the bucket that the host has loaded into the designated managed array.
   *
   * @return the array that contains the bucket
   */
  private static byte[] getCurrentBucket () {
    return ManagedArray.getRaw (BUCKET_BUFFER_ARRAY_INDEX);
  }

  /**
   * Generate a new path.
   *
   * @return a random path
   */
  private static short generateNewPath () {
    return Helper.nextRandomShort ();
  }

  /**
   * Reset the internal states. Should be called before each transaction.
   */
  private static void resetState () {
    _balanceDiff = 0;
    _updatedBalance = 0;
    _updatedCounter = 0;
    _currentLevel = 0;
    _currentIndex = 0;
    _currentState = SessionState.IDLE_COMPLETED;
    _evictVictimPos = 0;
  }

  /**
   * Load the household ID.
   *
   * @param apdu request APDU
   */
  public static void loadHouseholdId (APDU apdu) {
    // semantics: to load the household id
    // syntax:
    // cla, ins := DEFAULT, ORAM_LOAD_HOUSEHOLD_ID
    // p1, p2 := RFU
    // data[0-1] := (short) household id
    byte[] buffer = apdu.getBuffer ();
    _householdId = Helper.getShort (buffer, ISO7816.OFFSET_CDATA);
  }

  /**
   * Callback for when the index tree has completed lookup.
   *
   * @param path the path in the main tree for the household ID requested
   */
  public static void indexLookupCompleted (short path) {
    _path = path;
    _currentState = SessionState.READ;
  }

  /**
   * Send the response to host for a {@link CardInstructions#INS_ORAM_INSPECT_BUCKET} instruction.
   *
   * @param apdu         request APDU
   * @param updated      whether the bucket has been updated
   * @param nextLevel    the level from which the host should send the mext bucket
   * @param nextBucketId the id in the level from which the host should send the next bucket
   */
  private static void sendUpdateBucketResponse (APDU apdu, boolean updated, short nextLevel, short nextBucketId) {
    if (!ProtocolApplet.SKIP_PROCESSING)
      KeyStore.ORAMEncrypt (BUCKET_BUFFER_ARRAY_INDEX, (short) 4, BUCKET_BYTE_SIZE);

    Helper.sendUpdateBucketResponse (
        apdu, updated, (byte) BUCKET_BUFFER_ARRAY_INDEX,
        nextLevel, nextBucketId, false
    );
  }

  /**
   * Send the response to host for a {@link CardInstructions#INS_ORAM_INSPECT_BUCKET} instruction,
   * but also include the length of the envelope generated. This is used only for the very last
   * response in a transaction.
   *
   * @param apdu         request APDU
   * @param updated      whether the bucket has been updated
   * @param nextLevel    the level from which the host should send the mext bucket
   * @param nextBucketId the id in the level from which the host should send the next bucket
   * @param envelopeLen  length of the envelope in byte
   */
  private static void sendUpdateBucketResponse (APDU apdu, boolean updated, short nextLevel, short nextBucketId,
                                                short envelopeLen) {
    if (!ProtocolApplet.SKIP_PROCESSING)
      KeyStore.ORAMEncrypt (BUCKET_BUFFER_ARRAY_INDEX, (short) 4, BUCKET_BYTE_SIZE);

    Helper.sendUpdateBucketResponse (
        apdu, updated, (byte) BUCKET_BUFFER_ARRAY_INDEX,
        nextLevel, nextBucketId, false, envelopeLen
    );
  }


  /**
   * Inspect the bucket. At the time of calling, the bucket to inspect should have been
   * loaded into the designated managed array by issuing {@link CardInstructions#INS_LOAD_ARR}.
   * <p></p>
   * The card the proceeds to dispatch the control to corresponding functions depending
   * on the state of the protocol.
   *
   * @param apdu request APDU
   */
  public static void processInspectBucket (APDU apdu) {
    // semantics: to begin an update (read-and-write-back) for a particular id
    // syntax:
    // cla, ins := DEFAULT, ORAM_INSPECT_BUCKET
    // p1 := reset?
    // p2 := rfu
    // data[0-1] := (short) price if reset == true
    // buffer array := root bucket
    byte[] apduBuffer = apdu.getBuffer ();
    boolean reset = apduBuffer[ISO7816.OFFSET_P1] != 0;
    boolean forIndexORAM = apduBuffer[ISO7816.OFFSET_P2] != 0;
    if (forIndexORAM && _currentState != SessionState.WAIT_FOR_INDEX)
      Errno.setAndThrow (Errno.ERR_ORAM_WRONG_PHASE, ISO7816.SW_WRONG_P1P2);

    // reset states
    if (reset) {
      resetState ();
      _balanceDiff = Helper.getShort (apduBuffer, ISO7816.OFFSET_CDATA);
      _randomValue = Helper.getShort (apduBuffer, (short) (ISO7816.OFFSET_CDATA + Helper.TWO));
    }

    // decrypt the bucket buffer
    if (!ProtocolApplet.SKIP_PROCESSING)
      KeyStore.ORAMDecrypt ((short) 1, (short) 4, BUCKET_BYTE_SIZE);

    // dispatch depending on the phase
    switch (_currentState) {
      case SessionState.IDLE_COMPLETED:
        _currentState = SessionState.WAIT_FOR_INDEX;
      case SessionState.WAIT_FOR_INDEX:
        // special case: if we are at idle (i.e. starting a new session)
        // we need to first transfer control to index ORAM to get the
        // current path of our household ID
        IndexORAMWrapper.process (apdu);
        break;
      case SessionState.READ:
        inspectBucketReadPhase (apdu);
        break;
      case SessionState.WRITE:
        inspectBucketWritePhase (apdu);
        break;
      case SessionState.EVICT_STEM:
      case SessionState.EVICT_LEFT:
      case SessionState.EVICT_RIGHT:
        inspectBucketEvictPhase (apdu);
        break;
      default:
        Errno.setAndThrow (Errno.ERR_ORAM_WRONG_PHASE, ISO7816.SW_WRONG_DATA);
    }
  }

  public static void inspectBucketReadPhase (APDU apdu) {
    // check from root down to leaf on path to find household id
    // afterwards the updated current bucket should have been in bucket buffer
    // and current level and index incremented to next
    checkCurrentBucket ();

    // notably, if we have reached the end of the tree
    // we need to write the block with its new path back to the root bucket
    if (_currentLevel > TREE_DEPTH) {
      _path = generateNewPath ();
      _currentLevel = 0;
      _currentIndex = 0;
      _currentState = SessionState.WRITE;
    }

    // tell the host the next bucket we inquire
    sendUpdateBucketResponse (apdu, true, _currentLevel, _currentIndex);
  }

  /**
   * Check the current bucket for requested household ID and update the
   * balance if found.
   */
  private static void checkCurrentBucket () {
    // check from root down to leaf on path to find household id
    if (!ProtocolApplet.SKIP_PROCESSING) {
      byte[] bucket = getCurrentBucket ();
      for (short blockBase = 0; blockBase < BUCKET_BYTE_SIZE; blockBase += BLOCK_BYTE_SIZE) {
        short id = Helper.getShort (bucket, blockBase);
        if (id != _householdId) continue;

        // if found, remove the block from current bucket and set it to 0
        Helper.putShort (bucket, blockBase, DUMMY_BLOCK_ID);
        _updatedBalance = Helper.getShort (bucket, (short) (blockBase + 4));
        _updatedCounter = Helper.getShort (bucket, (short) (blockBase + 6));
        _updatedBalance += _balanceDiff;
        _updatedCounter++;
        break;
      }
    }

    // compute the next bucket to inquire from path
    _currentIndex <<= 1;
    if (Helper.nthBitIsOne (_path, _currentLevel)) _currentIndex++;
    _currentLevel++;
  }

  /**
   * Write the household block which we just accessed back to the root bucket
   * with a new path.
   *
   * @param apdu request APDU
   */
  public static void inspectBucketWritePhase (APDU apdu) {
    // since we've just done reading, we should have root bucket in bucket buffer
    // and the new path should have been generated too
    // we simply insert the block with the new path, then trigger evict
    if (!ProtocolApplet.SKIP_PROCESSING) {
      byte[] currentBucket = getCurrentBucket ();
      for (short blockBase = 0; blockBase < BUCKET_BYTE_SIZE; blockBase += BLOCK_BYTE_SIZE) {
        short id = Helper.getShort (currentBucket, blockBase);
        if (id != 0) continue;

        // we found an empty slot
        Util.setShort (currentBucket, blockBase, _householdId);
        Util.setShort (currentBucket, (short) (blockBase + 2), _path);
        Util.setShort (currentBucket, (short) (blockBase + 4), _updatedBalance);
        Util.setShort (currentBucket, (short) (blockBase + 6), _updatedCounter);
        break;
      }
    }

    // mark state
    _currentState = SessionState.EVICT_STEM;

    // set up evict states
    _currentLevel = 0;
    selectVictim ();
    _evictVictimPos = 0;

    sendUpdateBucketResponse (apdu, true, _currentLevel, _evictVictims[_evictVictimPos]);
  }

  /**
   * Select {@link MainORAM#EVICT_RATE} victims from a bucket.
   */
  private static void selectVictim () {
    // assumption: current level has been set
    short victimCount = (short) (1 << _currentLevel);
    short maxBucketId = (short) (1 << _currentLevel);
    if (victimCount > EVICT_RATE) victimCount = EVICT_RATE;
    _evictVictimCount = victimCount;
    for (byte i = 0; i < victimCount; i++) {
      while (true) {
        short candidate = (short) (Helper.nextRandomShort () % maxBucketId);
        if (candidate < 0) candidate = (short) -candidate;
        boolean found = false;
        for (byte j = 0; j < i; j++) {
          if (_evictVictims[j] == candidate) {
            found = true;
            break;
          }
        }

        // generate again if exists
        // otherwise we accept this candidate
        if (found) continue;
        _evictVictims[i] = candidate;
        break;
      }
    }
  }

  /**
   * Dispatch further depending on the eviction state.
   *
   * @param apdu reqeust APDU
   */
  public static void inspectBucketEvictPhase (APDU apdu) {
    switch (_currentState) {
      case SessionState.EVICT_STEM:
        inspectBucketEvictPhaseStem (apdu);
        break;
      case SessionState.EVICT_LEFT:
        inspectBucketEvictPhaseLeft (apdu);
        break;
      case SessionState.EVICT_RIGHT:
        inspectBucketEvictPhaseRight (apdu);
        break;
      default:
        Errno.setAndThrow (Errno.ERR_ORAM_WRONG_PHASE, ISO7816.SW_WRONG_DATA);
    }
  }

  /**
   * Removes the victims from their original bucket.
   *
   * @param apdu request APDU
   */
  public static void inspectBucketEvictPhaseStem (APDU apdu) {
    // in this phase, we visit the current victim and pick two
    // blocks to evict to the child buckets: if this bucket is
    // completely empty, we evict two dummy blocks (householdId = 0),
    // otherwise we evict one real and one dummy

    // the victim bucket should be in our bucket buffer

    // try to find a real block
    short realBlockBase = -1;
    for (short blockBase = 0; blockBase < BUCKET_BYTE_SIZE; blockBase += BLOCK_BYTE_SIZE) {
      short blockId = Helper.getHouseholdId (getCurrentBucket (), blockBase);
      if (blockId != DUMMY_BLOCK_ID) {
        realBlockBase = blockBase;
        break;
      }
    }

    // assign randomly evicted blocks to the left and right child
    _evictLeftHouseholdId = DUMMY_BLOCK_ID;
    _evictRightHouseholdId = DUMMY_BLOCK_ID;
    Helper.clearArray (_evictLeftBlock);
    Helper.clearArray (_evictRightBlock);
    if (realBlockBase != -1) {
      short path = Helper.getPath (getCurrentBucket (), realBlockBase);
      boolean realBlockGoesToLeft = Helper.nthBitIsOne (path, _currentLevel);
      if (realBlockGoesToLeft) {
        _evictLeftHouseholdId = Helper.getHouseholdId (getCurrentBucket (), realBlockBase);
        Util.arrayCopyNonAtomic (getCurrentBucket (), realBlockBase, _evictLeftBlock, (short) 0, BLOCK_BYTE_SIZE);
      } else {
        _evictRightHouseholdId = Helper.getHouseholdId (getCurrentBucket (), realBlockBase);
        Util.arrayCopyNonAtomic (getCurrentBucket (), realBlockBase, _evictRightBlock, (short) 0, BLOCK_BYTE_SIZE);
      }

      // clear current household
      Helper.putShort (getCurrentBucket (), realBlockBase, DUMMY_BLOCK_ID);
    }

    // we always start evicting the blocks from the left child
    // to ensure obliviousness
    _currentState = SessionState.EVICT_LEFT;

    // left child index = cur * 2 + 1
    sendUpdateBucketResponse (apdu, true, (short) (_currentLevel + 1),
        (short) ((_currentIndex << 1) + 1));
  }

  /**
   * Find an empty block in the current bucket.
   *
   * @return the index of the first empty block in the current bucket, or -1 if none found
   */
  private static short findEmptyBlockBaseInCurrentBucket () {
    for (short blockBase = 0; blockBase < BUCKET_BYTE_SIZE; blockBase += BLOCK_BYTE_SIZE) {
      if (Helper.getHouseholdId (getCurrentBucket (), blockBase) == DUMMY_BLOCK_ID)
        return blockBase;
    }

    return -1;
  }

  /**
   * Insert the removed block into the left bucket.
   *
   * @param apdu request APDU
   */
  public static void inspectBucketEvictPhaseLeft (APDU apdu) {
    // here again we assume that the bucket is our bucket buffer already

    // find empty bucket
    short emptySlot = findEmptyBlockBaseInCurrentBucket ();
    if (emptySlot == -1)
      Errno.setAndThrow (Errno.ERR_ORAM_BUCKET_FULL, ISO7816.SW_WRONG_DATA);

    // write the evicted left block into the slot
    Helper.putShort (getCurrentBucket (), emptySlot, _evictLeftHouseholdId);
    Util.arrayCopyNonAtomic (_evictLeftBlock, (short) 0, getCurrentBucket (), emptySlot, BLOCK_BYTE_SIZE);

    // set the state to right
    _currentState = SessionState.EVICT_RIGHT;

    // right child index = cur * 2
    sendUpdateBucketResponse (apdu, true, (short) (_currentLevel + 1),
        (short) ((_currentIndex << 1)));
  }

  /**
   * Insert the removed block into the right bucket.
   *
   * @param apdu request APDU
   */
  public static void inspectBucketEvictPhaseRight (APDU apdu) {
    // as always, the bucket should be in out bucket buffer already

    // find empty bucket
    short emptySlot = findEmptyBlockBaseInCurrentBucket ();
    if (emptySlot == -1)
      Errno.setAndThrow (Errno.ERR_ORAM_BUCKET_FULL, ISO7816.SW_WRONG_DATA);

    // write the evicted right block into the slot
    Helper.putShort (getCurrentBucket (), emptySlot, _evictRightHouseholdId);
    Util.arrayCopyNonAtomic (_evictRightBlock, (short) 0, getCurrentBucket (), emptySlot, BLOCK_BYTE_SIZE);

    // if we have reached the end of the victim list for this level
    // go deeper, and if we have reached the bottom of the tree, stop
    // done with this ORAM update, tell host too
    _evictVictimPos++;
    if (_evictVictimPos >= _evictVictimCount) {
      // move down one level
      _currentLevel++;
      if ((_currentLevel + 1) > TREE_DEPTH) {
        _currentState = SessionState.IDLE_COMPLETED;

        // processing finished, generate envelope
        short envelopeLen = PedersenProtocol.computeEnvelope (_updatedBalance, _updatedCounter, _householdId, _randomValue);
        sendUpdateBucketResponse (apdu, true, (short) 0xFFFF, (short) 0xFFFF, envelopeLen);
      } else {
        selectVictim ();
        _evictVictimPos = 0;
        _currentState = SessionState.EVICT_STEM;
        _currentIndex = _evictVictims[_evictVictimPos];
        sendUpdateBucketResponse (apdu, true, (short) _currentLevel, _currentIndex);
      }
    } else {
      // move forward to the next victim in this level
      _currentState = SessionState.EVICT_STEM;
      _currentIndex = _evictVictims[_evictVictimPos];
      sendUpdateBucketResponse (apdu, true, (short) _currentLevel, _currentIndex);
    }
  }

  /**
   * Get the current household ID.
   *
   * @return the current household ID loaded by {@link MainORAM#loadHouseholdId(APDU)}
   */
  public static short getCurrentHouseholdId () {
    return _householdId;
  }
}
