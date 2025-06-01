package test.oram.recursive;

import javacard.framework.APDU;
import javacard.framework.ISO7816;

/**
 * Index ORAM maps a household ID to its path in the main ORAM.
 * <p>
 * It works as follows:
 * We start from a fixed path Pe for the entry point navigator block Be
 * We find Be on Pe, containing P(Be*2) and P(Be*2+1)
 * We choose P(Be*2) based on bit(targetHouseholdId, navigatorDepth)
 * We generate P'(Be*2), store it in Be
 * We do not generate new path for Be
 * We find Be*2 on P(Be*2), get P(Be*4)
 * We remove and reinsert Be*2 at the root with path P'(Be*2)
 * We evict
 * Repeat until we reach navigatorDepth = mainDepth/2
 * We get a final P(Be*mainDepth)
 * We remove and reinsert
 * We evict
 * We return this path
 * <p>
 * Structurally, this class wraps around the {@link IndexORAM}, resets and sets its
 * internal states, and collects the result and call back to {@link MainORAM}
 * when the lookup is finished.
 */
public class IndexORAMWrapper {
  private static class State {
    public final static byte IDLE = 0;
    public final static byte INDEX_RUNNING = 1;
  }

  // the root path where we always start our search, 0 is left unused
  public static final short ROOT_PATH = 1;

  // tracks the current depth in the index tree
  private static short currentDepth = 0;

  // for every lookup, we need to assign a new path to the block we accessed in the index tree
  // but this path will also need to be stored in its upper level navigator block
  // thus, we generate the path for the NEXT navigator block already at its upper level
  // navigator block's access (e.g. we generate the new path for nav block 81 at the time
  // we find the nav block 40)
  private static short newSelfPath = 0;
  private static short newNextPath = 0;

  // the path to the current navigator/leaf block we are searching for
  private static short currentPath = 1;

  // the current navigator/leaf block we are searching for
  private static short currentIndexId = 0;

  // the current state
  private static byte currentState = State.IDLE;

  // the target household ID whose path in the main ORAM we want to find
  private static short targetHouseholdId = 0;

  // and the translated leaf block that we want to find in the index tree
  private static short targetIndexId = 0;

  /**
   * Set the tree depth for the index tree.
   *
   * @param apdu request APDU
   */
  public static void setTreeDepth (APDU apdu) {
    byte[] buffer = apdu.getBuffer ();
    byte depth = buffer[ISO7816.OFFSET_P1];

    if (depth < 0 || depth > 32)
      Errno.setAndThrow (Errno.ERR_ORAM_UNSUPPORTED_TREE_DEPTH, ISO7816.SW_WRONG_P1P2);

    MainORAM.TREE_DEPTH = depth;
    IndexORAM.TREE_DEPTH = depth;

    apdu.setOutgoingAndSend ((short) 0, (short) 0);
  }

  /**
   * Get the new next path (i.e. the new path for the next navigator block).
   *
   * @return the new next path
   */
  public static short getNewNextPath () {
    return newNextPath;
  }

  /**
   * Get the new self path (i.e. the new path for the current navigator block).
   *
   * @return the new self path
   */
  public static short getNewSelfPath () {
    return newSelfPath;
  }

  /**
   * Tells if we should take the left child when descending in the index tree.
   *
   * @return if we should go to the left
   */
  public static boolean nextLevelIsOnTheLeft () {
    return !Helper.nthBitIsOne (targetIndexId, (short) (currentDepth + 1));
  }

  /**
   * The main entry point. It is called when {@link CardInstructions#INS_ORAM_INSPECT_BUCKET}
   * is issued and the {@link MainORAM} has not received the path from the index tree.
   * <p></p>
   * The wrapper then resets and sets the correct state for {@link IndexORAM}
   * and sends it off to perform the lookup. Upon completion of every round,
   * we process one more bit in the household ID until we reach the bottom blocks
   * in the index trees that contain the paths in the main tree. Then we call back
   * into {@link MainORAM} and handles back the control of subsequent
   * {@link CardInstructions#INS_ORAM_INSPECT_BUCKET} commands.
   *
   * @param apdu request APDU
   */
  public static void process (APDU apdu) {
    switch (currentState) {
      case State.IDLE:
        // then we start a new session
        // first we acquire the target household id from the main oram
        targetHouseholdId = MainORAM.getCurrentHouseholdId ();
        // basically we map the household to the target block we will look for in the index tree
        // this means: 80 / 2 + 2 ^ (depth - 1)
        targetIndexId = (short) ((short) (targetHouseholdId >> 1) | ((short) (1 << (IndexORAM.TREE_DEPTH - 1))));

        // then we reset the index oram and supply it with the initial
        // navigator id = householdId(0)
        currentPath = ROOT_PATH;
        currentIndexId = 1;  // we start from 1

        // the new path for the current index block is determined by the last index block (must match)
        // except for the case of the entry point block where it is always located on the root path
        newSelfPath = currentIndexId == 1 ? ROOT_PATH : newNextPath;
        newNextPath = Helper.nextRandomShort ();
        currentDepth = 0;
        IndexORAM.resetEvictCounter ();
        IndexORAM.resetState (currentIndexId, currentPath);

        // then we ask the host to send us the root bucket from the index oram tree
        // and switch our state so we can pass the subsequent requests to index oram
        currentState = State.INDEX_RUNNING;
        Helper.sendUpdateBucketResponse (apdu, false, IndexORAM.BUCKET_BUFFER_ARRAY_INDEX, (short) 0, (short) 0, true);
        break;
      case State.INDEX_RUNNING:
        IndexORAM.processInspectBucket (apdu);
        break;
      default:
        Errno.setAndThrow (Errno.ERR_INDEX_ORAM_ILLEGAL_STATE, ISO7816.SW_WRONG_DATA);
    }
  }

  /**
   * Callback for when {@link IndexORAM} finishes one round of lookup.
   * We then advance 1 bit in the translated index ID from the target household ID,
   * and sets {@link IndexORAM} off until we've consumed all the bits, at
   * which time, the path associated with the target household ID should be
   * in the {@code oldNextPath} parameter.
   *
   * @param apdu        request APDU
   * @param oldNextPath the next path (i.e. that of the next navigator block)
   *                    from the round of lookup that has just completed
   */
  public static void completed (APDU apdu, short oldNextPath) {
    // we advance the navigator state
    currentIndexId <<= 1;
    currentDepth++;
    if (Helper.nthBitIsOne (targetIndexId, currentDepth)) currentIndexId += 1;

    // if we have reached the bottom of the index oram tree,
    // then we have the path in `oldNextPath` now
    // return and reset
    if ((short) (currentDepth) >= MainORAM.TREE_DEPTH) {
      currentState = State.IDLE;
      MainORAM.indexLookupCompleted (oldNextPath);
      Helper.sendUpdateBucketResponse (apdu, true, IndexORAM.BUCKET_BUFFER_ARRAY_INDEX, (short) 0, (short) 0, false);
      return;
    }

    // for index tree, every lookup should have a hit
    if (!IndexORAM.hasFoundBlock ())
      Errno.setAndThrow (Errno.ERR_INDEX_ORAM_NO_HIT, ISO7816.SW_WRONG_DATA);

    // set the paths
    currentPath = oldNextPath;
    newSelfPath = newNextPath;
    newNextPath = Helper.nextRandomShort ();

    // re-initialise the index oram
    IndexORAM.resetState (currentIndexId, currentPath);
    Helper.sendUpdateBucketResponse (apdu, true, IndexORAM.BUCKET_BUFFER_ARRAY_INDEX, (short) 0, (short) 0, true);
  }
}
