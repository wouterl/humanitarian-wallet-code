@file:OptIn(ExperimentalStdlibApi::class)

package kg.smartcard.recursive

import java.math.BigInteger
import kotlin.random.Random
import kotlin.random.asJavaRandom


data class Config(val p: BigInteger, val q: BigInteger, val g: BigInteger, val h: BigInteger) {
  companion object {
    fun generate(): Config {
      // first, generate primes p and q such that q divides p-1
      // using the way you'd generate a schnorr group with
      val q = BigInteger.probablePrime(480, Random.asJavaRandom())
      var r = BigInteger.ONE
      var p = q * r + BigInteger.ONE
      while (true) {
        if (p.isProbablePrime(5)) break
        r += BigInteger.ONE
        p = q * r + BigInteger.ONE
      }

      // then we try to find two generators of Gq: g and h
      var i = BigInteger.TWO
      var g = i.modPow(r, p)
      while (true) {
        if (g != BigInteger.ONE) break
        i += BigInteger.ONE
        g = i.modPow(r, p)
      }

      i += BigInteger.ONE
      var h = i.modPow(r, p)
      while (true) {
        if (h != BigInteger.ONE) break
        i += BigInteger.ONE
        h = i.modPow(r, p)
      }

      return Config(p, q, g, h)
    }
  }

  fun randomInZq(): BigInteger {
    var candidate = BigInteger(q.bitLength() - 2, Random.asJavaRandom())
    while (true) {
      if (candidate < q) return candidate
      candidate = BigInteger(q.bitLength() - 2, Random.asJavaRandom())
    }
  }

  fun commit(m: BigInteger): Commitment {
    val s = randomInZq()
    val c = g.modPow(m, q).multiply(h.modPow(s, q)).mod(q)
    return Commitment(s, c)
  }

  fun verify(m: BigInteger, c: Commitment): Boolean {
    return c.c.mod(q) == g.modPow(m, q).multiply(h.modPow(c.s, q)).mod(q)
  }
}


data class Commitment(val s: BigInteger, val c: BigInteger) {
  operator fun plus(another: Commitment): Commitment {
    return Commitment(s + another.s, c * another.c)
  }
}


fun main() {
  val config = Config.generate()
  val m = config.randomInZq()
  val c = config.commit(m)
  val r = config.verify(m, c)
  println(r)
  val m2 = config.randomInZq()
  val c2 = config.commit(m2)
  val r2 = config.verify(m2, c2)
  println(r2)
  val c3 = c + c2
  val m3 = m + m2
  assert(m3 < config.q)
  val r3 = config.verify(m3, c3)
  println(r3)

  println(config.g.toByteArray().toHexString())
  println(config.h.toByteArray().toHexString())
  println(config.q.toByteArray().toHexString())
}