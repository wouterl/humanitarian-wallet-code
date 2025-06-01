package test.oram.recursive;

public class PedersenEC {
  public static Math.ECPoint G;
  public static Math.ECPoint H;

  public static void initialise () {
    G = MathHelper.cloneECPoint (MathHelper.generator);
    H = MathHelper.cloneECPoint (MathHelper.saltGenerator);
  }

  public static void reset () {
    G.copy (MathHelper.generator);
    H.copy (MathHelper.saltGenerator);
  }

  public static void commit (short message, short salt, Math.ECPoint out) {
    // reset states
    reset ();

    // compute
    MathHelper.multiply (H, salt);
    MathHelper.multiply (G, message);
    G.add (H);

    // copy to caller-supplied point to avoid point construction costs
    out.copy (G);
  }

  public static Math.ECPoint commit (short message, short salt) {
    // reset states
    Math.ECPoint point = MathHelper.cloneECPoint (G);
    commit (message, salt, point);
    return point;
  }

  public static boolean verify (Math.ECPoint commitment, short message, short salt) {
    // reset states
    reset ();

    // compute
    MathHelper.multiply (H, salt);
    MathHelper.multiply (G, message);
    G.add (H);

    // finally, we compare G against the supplied commitment
    return G.isEqual (commitment);
  }
}


