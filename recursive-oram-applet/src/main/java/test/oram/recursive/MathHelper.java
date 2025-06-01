package test.oram.recursive;

import javacard.framework.JCSystem;

public class MathHelper {
  public static Math.ResourceManager resourceManager;
  public static Math.ECCurve mainCurve;
  public static Math.ECPoint generator;
  public static Math.ECPoint saltGenerator;

  public static void initialise () {
    Math.OperationSupport.getInstance ().setCard (Math.OperationSupport.SIMULATOR);

    resourceManager = new Math.ResourceManager ((short) 128);
    resourceManager.memAlloc.setAllAllocatorsEEPROM ();
  }

  public static void loadBigNat(Math.BigNat target, byte[] source, short offset, short len) {
    target.fromByteArray (source, offset, len);
  }

  public static Math.ECPoint cloneECPoint (Math.ECPoint copyFrom) {
    Math.ECPoint newPoint = new Math.ECPoint (mainCurve);
    newPoint.copy (copyFrom);
    return newPoint;
  }

  public static Math.BigNat makeBigNat (short byteSize) {
    return new Math.BigNat (byteSize, JCSystem.MEMORY_TYPE_TRANSIENT_DESELECT, resourceManager);
  }

  private static Math.ECPoint tempPoint;

  /**
   * We supply a simple double-and-add SW implementation here. It probably is not
   * as fast as the HW implementation, nor is it leak-proof (i.e. runtime is not constant
   * so it is vulnerable to timing attacks), but at least it produces consistent results.
   * <p>
   * The result is stored in the input {@link Math.ECPoint} object.
   *
   * @param p     a point on an elliptic curve
   * @param value the value to multiply the curve with
   */
  public static void multiply (Math.ECPoint p, short value) {

    // only allows a short value to be multiplied so far
    // first find the MSB in value that is 1
    short i = 16;
    tempPoint.copy (p);
    for (; i >= 0; i--)
      if ((short) (value >> (short) (i - 1)) != (short) 0)
        break;

    // then for the effective bits we double and then if 1 also add
    i -= 2;
    while (i >= 0) {
      p.makeDouble ();  // HW-backed doubling seems to be fine
      if ((short) ((short) (value >> (short) (i)) & (short) 0x1) == (short) 1)
        p.add (tempPoint);
      i--;
    }
  }
}
