package test.oram.recursive;

import javacard.framework.APDU;
import javacard.framework.ISO7816;
import javacard.framework.Util;


/**
 * The index ORAM tree is basically a copy of the main tree.
 * Thus please refer to {@link MainORAM} for documentation.
 */
public class IndexORAM {
  public static class SessionState {
    public static final byte READ = 0x00;
    public static final byte WRITE = 0x01;
    public static final byte EVICT_STEM = 0x02;
    public static final byte EVICT_LEFT = 0x03;
    public static final byte EVICT_RIGHT = 0x04;
    public static final byte COMPLETED = 0x05;
  }

  public static final short DUMMY_BLOCK_ID = 0;
  public static final short BLOCK_BYTE_SIZE = (short) 8;
  public static final short BLOCK_PER_BUCKET = (short) 4;
  public static final short BUCKET_BYTE_SIZE = BLOCK_BYTE_SIZE * BLOCK_PER_BUCKET;
  public static final byte BUCKET_BUFFER_ARRAY_INDEX = 2;
  public static byte TREE_DEPTH = 16;
  public static final byte EVICT_RATE = 4;
  public static final byte EVICT_THRESHOLD = 4;
  private static short _householdId = -1;
  private static short _path = 0;
  private static short contentHigher = 0;
  private static short contentLower = 0;
  private static byte _currentLevel = -1;
  private static short _currentIndex = -1;
  private static byte _currentState = SessionState.READ;
  private static final short[] _evictVictims = new short[EVICT_RATE];
  private static short _evictVictimCount = 0;
  private static byte _evictVictimPos = 0;
  private static short _evictLeftHouseholdId = 0;
  private static short _evictRightHouseholdId = 0;
  private static final byte[] _evictLeftBlock = new byte[BLOCK_BYTE_SIZE];
  private static final byte[] _evictRightBlock = new byte[BLOCK_BYTE_SIZE];

  private static byte _evictCounter = 0;

  private static boolean _foundBlock = false;

  public static void initialise () {
  }

  private static byte[] getCurrentBucket () {
    return ManagedArray.getRaw (BUCKET_BUFFER_ARRAY_INDEX);
  }

  public static void resetState (short householdId, short path) {
    _currentLevel = 0;
    _currentIndex = 0;
    _currentState = SessionState.READ;
    _evictVictimPos = 0;
    _householdId = householdId;
    _path = path;
    _foundBlock = ProtocolApplet.SKIP_PROCESSING;
  }

  public static void resetEvictCounter () {
    _evictCounter = 0;
  }

  public static boolean hasFoundBlock () {
    return _foundBlock;
  }

  private static void sendUpdateBucketResponse (APDU apdu, boolean updated, short nextLevel, short nextBucketId) {
    if (!ProtocolApplet.SKIP_PROCESSING)
      KeyStore.ORAMEncrypt (BUCKET_BUFFER_ARRAY_INDEX, (short) 4, BUCKET_BYTE_SIZE);

    Helper.sendUpdateBucketResponse (apdu, updated, BUCKET_BUFFER_ARRAY_INDEX,
        nextLevel, nextBucketId, true);
  }

  public static void processInspectBucket (APDU apdu) {
    // semantics: to begin an update (read-and-write-back) for a particular id
    // syntax:
    // cla, ins := DEFAULT, ORAM_INSPECT_BUCKET
    // p1 := reset?
    // p2 := RFU
    // data[0-1] := (short) price if reset == true
    // buffer array := root bucket
    byte[] apduBuffer = apdu.getBuffer ();
    boolean reset = apduBuffer[ISO7816.OFFSET_P1] != 0;

    // wrapper now resets the state for us

    // decrypt the bucket buffer
    if (!ProtocolApplet.SKIP_PROCESSING)
      KeyStore.ORAMDecrypt (BUCKET_BUFFER_ARRAY_INDEX, (short) 4, BUCKET_BYTE_SIZE);

    // dispatch depending on the phase
    switch (_currentState) {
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
    // also notably, here we do not generate the new path ourselves, but
    // use the one wrapper supplies
    if (_currentLevel > (TREE_DEPTH)) {
      _path = IndexORAMWrapper.getNewSelfPath ();
      _currentLevel = 0;
      _currentIndex = 0;
      _currentState = SessionState.WRITE;
    }

    // tell the host the next bucket we inquire
    sendUpdateBucketResponse (apdu, true, _currentLevel, _currentIndex);
  }

  private static void checkCurrentBucket () {
    // check from root down to leaf on path to find household id
    byte[] bucket = getCurrentBucket ();
    if (!ProtocolApplet.SKIP_PROCESSING) {
      for (short blockBase = 0; blockBase < BUCKET_BYTE_SIZE; blockBase += BLOCK_BYTE_SIZE) {
        short id = Helper.getShort (bucket, blockBase);
        if (id != _householdId) continue;

        // if found, remove the block from current bucket and set it to 0
        Helper.putShort (bucket, blockBase, DUMMY_BLOCK_ID);
        contentHigher = Helper.getShort (bucket, (short) (blockBase + 4));
        contentLower = Helper.getShort (bucket, (short) (blockBase + 6));
//      TreeHelper.debug ("found bucket for index id %d, left path: (for %d) %s, right path (for %d) %s",
//          _currentIndex, _currentIndex * 2, TreeHelper.path (contentHigher),
//          _currentIndex * 2 + 1, TreeHelper.path (contentLower));
        _foundBlock = true;
        break;
      }

    }
    // compute the next bucket to inquire from path
    _currentIndex <<= 1;
    if (Helper.nthBitIsOne (_path, _currentLevel)) _currentIndex++;
    _currentLevel++;
  }

  public static void inspectBucketWritePhase (APDU apdu) {
    // since we've just done reading, we should have root bucket in bucket buffer
    // and the new path should have been generated too
    // we simply insert the block with the new path, then trigger evict
    byte[] currentBucket = getCurrentBucket ();
    if (!ProtocolApplet.SKIP_PROCESSING) {
      for (short blockBase = 0; blockBase < BUCKET_BYTE_SIZE; blockBase += BLOCK_BYTE_SIZE) {
        short id = Helper.getShort (currentBucket, blockBase);
        if (id != 0) continue;

        // we found an empty slot
        Util.setShort (currentBucket, blockBase, _householdId);
        Util.setShort (currentBucket, (short) (blockBase + 2), _path);
        // special case: here we depend on the result supplied from the wrapper
        // to know if it's the higher or lower content that should be overwritten with the new path
        if (IndexORAMWrapper.nextLevelIsOnTheLeft ()) {
          // overwrite the higher part
          Util.setShort (currentBucket, (short) (blockBase + 4), IndexORAMWrapper.getNewNextPath ());
          Util.setShort (currentBucket, (short) (blockBase + 6), contentLower);
        } else {
          Util.setShort (currentBucket, (short) (blockBase + 4), contentHigher);
          Util.setShort (currentBucket, (short) (blockBase + 6), IndexORAMWrapper.getNewNextPath ());
        }
        break;
      }
    }

    _evictCounter++;
    if (_evictCounter >= EVICT_THRESHOLD) {
      // mark state
      _evictCounter = 0;
      _currentState = SessionState.EVICT_STEM;

      // set up evict states
      _currentLevel = 0;
      selectVictim ();
      _evictVictimPos = 0;

      sendUpdateBucketResponse (apdu, true, _currentLevel, _evictVictims[_evictVictimPos]);
    } else {
      _currentState = SessionState.COMPLETED;
      IndexORAMWrapper.completed (apdu,
          IndexORAMWrapper.nextLevelIsOnTheLeft () ? contentHigher : contentLower);
    }
  }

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

  public static void inspectBucketEvictPhaseStem (APDU apdu) {
    // in this phase, we visit the current victim and pick two
    // blocks to evict to the child buckets: if this bucket is
    // completely empty, we evict two dummy blocks (householdId = 0),
    // otherwise we evict one real and one dummy

    // the victim bucket should be in our bucket buffer at this point

    // try to find a real block
    short realBlockBase = -1;
    if (!ProtocolApplet.SKIP_PROCESSING) {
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
    }

    // we always start evicting the blocks from the left child
    // to ensure obliviousness
    _currentState = SessionState.EVICT_LEFT;

    // left child index = cur * 2 + 1
    sendUpdateBucketResponse (apdu, true, (short) (_currentLevel + 1),
        (short) ((_currentIndex << 1) + 1));
  }

  private static short findEmptyBlockBaseInCurrentBucket () {
    for (short blockBase = 0; blockBase < BUCKET_BYTE_SIZE; blockBase += BLOCK_BYTE_SIZE) {
      if (Helper.getHouseholdId (getCurrentBucket (), blockBase) == DUMMY_BLOCK_ID)
        return blockBase;
    }

    return -1;
  }

  public static void inspectBucketEvictPhaseLeft (APDU apdu) {
    // here again we assume that the bucket is our bucket buffer already

    // find empty bucket
    if (!ProtocolApplet.SKIP_PROCESSING) {
      short emptySlot = findEmptyBlockBaseInCurrentBucket ();
      if (emptySlot == -1)
        Errno.setAndThrow (Errno.ERR_ORAM_BUCKET_FULL, ISO7816.SW_WRONG_DATA);

      // write the evicted left block into the slot
      Helper.putShort (getCurrentBucket (), emptySlot, _evictLeftHouseholdId);
      Util.arrayCopyNonAtomic (_evictLeftBlock, (short) 0, getCurrentBucket (), emptySlot, BLOCK_BYTE_SIZE);
    }

    // set the state to right
    _currentState = SessionState.EVICT_RIGHT;

    // right child index = cur * 2
    sendUpdateBucketResponse (apdu, true, (short) (_currentLevel + 1),
        (short) ((_currentIndex << 1)));
  }

  public static void inspectBucketEvictPhaseRight (APDU apdu) {
    // as always, the bucket should be in out bucket buffer already

    if (!ProtocolApplet.SKIP_PROCESSING) {
      // find empty bucket
      short emptySlot = findEmptyBlockBaseInCurrentBucket ();
      if (emptySlot == -1)
        Errno.setAndThrow (Errno.ERR_ORAM_BUCKET_FULL, ISO7816.SW_WRONG_DATA);

      // write the evicted right block into the slot
      Helper.putShort (getCurrentBucket (), emptySlot, _evictRightHouseholdId);
      Util.arrayCopyNonAtomic (_evictRightBlock, (short) 0, getCurrentBucket (), emptySlot, BLOCK_BYTE_SIZE);
    }

    // if we have reached the end of the victim list for this level
    // go deeper, and if we have reached the bottom of the tree, stop
    // done with this ORAM update, tell host too
    _evictVictimPos++;
    if (_evictVictimPos >= _evictVictimCount) {
      // move down one level
      _currentLevel++;
      if ((_currentLevel + 2) >= TREE_DEPTH) {
        _currentState = SessionState.COMPLETED;
        IndexORAMWrapper.completed (apdu,
            IndexORAMWrapper.nextLevelIsOnTheLeft () ? contentHigher : contentLower);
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
}
