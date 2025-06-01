package kg.smartcard.recursive;

import org.bouncycastle.math.ec.ECCurve
import org.bouncycastle.math.ec.ECPoint
import org.bouncycastle.math.ec.custom.sec.SecP256K1Curve
import test.oram.recursive.*
import java.math.BigInteger
import kotlin.random.Random
import kotlin.random.asJavaRandom


/**
 * An example implementation of the Pedersen commitment in EC form.s
 * We use the SecP256r1 curve for convenience's sake.
 */
class PedersenECCommiter(val G: ECPoint, val H: ECPoint) {
  data class PedersenECCommitment(val commitment: ECPoint, val r: BigInteger) {
    operator fun plus(envelop: PedersenECCommitment): PedersenECCommitment {
      return PedersenECCommitment(
        this.commitment.add(envelop.commitment),
        this.r.add(envelop.r)
      )
    }
  }

  fun commit(value: BigInteger): PedersenECCommitment = commit(value, randomValueInZq)

  fun commit(value: BigInteger, s: BigInteger): PedersenECCommitment {
    val commitment = G.multiply(value).add(H.multiply(s))
    return PedersenECCommitment(commitment, s)
  }

  fun verify(value: BigInteger, envelop: PedersenECCommitment): Boolean {
    return G.multiply(value).add(H.multiply(envelop.r))
      .equals(envelop.commitment)
  }

  companion object {
    val curve: ECCurve = SecP256K1Curve()
    val order = curve.order
    val generator = curve.decodePoint(Math.SecP256k1.G)

    val randomPointOnCurve: ECPoint get() = generator.multiply(randomValueInZq)
    val randomValueInZq: BigInteger
      get() {
        // make sure that the generated number is not too big
        // otherwise their sum might overflow q
        var candidate = BigInteger(order.bitLength() - 2, Random.asJavaRandom())
        while (true) {
          if (candidate < order) break
          candidate = BigInteger(order.bitLength() - 2, Random.asJavaRandom())
        }
        return candidate
      }

    fun new() = PedersenECCommiter(randomPointOnCurve, randomPointOnCurve)
  }
}


fun PedersenECCommiter.commit(message: Short, salt: Short) =
  commit(BigInteger.valueOf(message.toLong()), BigInteger.valueOf(salt.toLong()))


infix fun Math.ECPoint.contentEquals(ecPoint: ECPoint): Boolean {
  val bc = ecPoint.getEncoded(false)
  val arr = ByteArray(240)
  this.encode(arr, 0.toShort(), false)
  return bc.zip(arr).all { (a, b) -> a == b }
}


fun main() {
  val commiter = PedersenECCommiter.new()

  repeat(30) {
    val value = PedersenECCommiter.randomValueInZq
    val envelop = commiter.commit(value)

    val anotherValue = PedersenECCommiter.randomValueInZq
    val anotherEnvelop = commiter.commit(anotherValue)

    // result should be T,T,F,F
    assert(commiter.verify(value, envelop))
    assert(commiter.verify(anotherValue, anotherEnvelop))
    assert(!commiter.verify(value, anotherEnvelop))
    assert(!commiter.verify(anotherValue, envelop))

    // combine commitment
    val value3 = value + anotherValue
    val env3 = envelop + anotherEnvelop
    assert(commiter.verify(value3, env3))
    assert(!commiter.verify(value3, envelop))
    assert(!commiter.verify(anotherValue, env3))
  }


  // test javacard impl
  Helper.initialise()
  MathHelper.initialise()
  PedersenEC.initialise()

  val bcCommiter = PedersenECCommiter(
    PedersenECCommiter.generator,
    PedersenECCommiter.generator.multiply(BigInteger.valueOf(16))
  )
  assert(PedersenEC.G contentEquals bcCommiter.G)
  assert(PedersenEC.H contentEquals bcCommiter.H)
  val out1 = MathHelper.cloneECPoint(MathHelper.generator)
  val out2 = MathHelper.cloneECPoint(MathHelper.generator)

  repeat(30) {
    PedersenEC.reset()

    // make sure that m1 + s1 is still within range
    val m1 = Random.nextInt().mod((Short.MAX_VALUE / 2).toShort())
    val s1 = Random.nextInt().mod((Short.MAX_VALUE / 2).toShort())

    PedersenEC.commit(m1, s1, out1)
    val bcc1 = bcCommiter.commit(m1, s1)

    assert(PedersenEC.verify(out1, m1, s1))
    assert(out1.contentEquals(bcc1.commitment))


    val m2 = Random.nextInt().mod(Short.MAX_VALUE)
    val s2 = Random.nextInt().mod(Short.MAX_VALUE)

    PedersenEC.commit(m2, s2, out2)
    val bcc2 = bcCommiter.commit(m2, s2)

    assert(PedersenEC.verify(out2, m2, s2))
    assert(out2.contentEquals(bcc2.commitment))


    val m3 = (m1 + m2).toShort()
    val s3 = (s1 + s2).toShort()
    out1.add(out2)
    assert(PedersenEC.verify(out1, m3, s3))
  }

  println("Done")
}
