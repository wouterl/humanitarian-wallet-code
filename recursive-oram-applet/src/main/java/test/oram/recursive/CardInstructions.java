package test.oram.recursive;

/**
 * Definition of instructions supported by this applet.
 * Each instruction takes 1 byte (INS byte in APDU).
 */
public class CardInstructions {
  // applet class byte
  public static final byte APP_CLASS = (byte) 0x80;

  // applet instruction bytes
  public static final byte INS_GET_LAST_ERROR = 0x00;
  public static final byte INS_LOAD_KEY = 0x01;
  public static final byte INS_DUMP_KEY = 0x05;

  public static final byte INS_LOAD_ARR = 0x06;
  public static final byte INS_DUMP_ARR = 0x07;

  public static final byte INS_ORAM_LOAD_HOUSEHOLD_ID = 0x09;
  public static final byte INS_ORAM_INSPECT_BUCKET = 0x0A;

  public static final byte INS_NAIVE_ORAM_LOAD_HOUSEHOLD_ID = 0x0B;
  public static final byte INS_NAIVE_ORAM_PROCESS_CHUNK = 0x0C;
  public static final byte INS_NAIVE_ORAM_SET_CAPACITY = 0x0D;

  public static final byte INS_ORAM_TRANSFER_CONTROL_TO_INDEX_WRAPPER = 0x0E;
  public static final byte INS_ORAM_BENCHMARK = 0x0F;

  public static final byte INS_INIT_TRANSIENT_ARR = 0x10;
  public static final byte INS_ORAM_SET_TREE_DEPTH = 0x11;

  public static final byte INS_DISABLE_PROCESSING = 0x12;

  public static final byte INS_GET_PEDERSEN_GENERATOR = 0x15;
  public static final byte INS_LOAD_PEDERSEN_PARAMETERS = 0x16;
}
