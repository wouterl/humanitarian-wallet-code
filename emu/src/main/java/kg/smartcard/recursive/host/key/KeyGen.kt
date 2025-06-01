package kg.smartcard.recursive.host.key

import javacard.security.AESKey
import javacard.security.ECPrivateKey
import javacard.security.ECPublicKey
import javacard.security.KeyBuilder
import javacard.security.KeyPair
import kotlin.random.Random

fun genECDSAKeyPairForCard(): Pair<ECPublicKey, ECPrivateKey> {
  val sk = KeyBuilder.buildKey(
    KeyBuilder.TYPE_EC_FP_PRIVATE,
    KeyBuilder.LENGTH_EC_FP_256, false
  ) as ECPrivateKey
  val pk = KeyBuilder.buildKey(
    KeyBuilder.TYPE_EC_FP_PUBLIC,
    KeyBuilder.LENGTH_EC_FP_256, false
  ) as ECPublicKey

  val keyPair = KeyPair(pk, sk)
  keyPair.genKeyPair()

  val pkBuf = ByteArray(65)
  val pkModLen = pk.getW(pkBuf, 0)
  assert(pkModLen.toInt() == 65)
  val skBuf = ByteArray(32)
  val skModLen = sk.getS(skBuf, 0)
  assert(skModLen.toInt() == 32)

  return pk to sk
}


fun getPRFKey(): ByteArray =
  Random.nextBytes(32)


fun genORAMKey(): AESKey {
  val key = KeyBuilder.buildKey(KeyBuilder.TYPE_AES, KeyBuilder.LENGTH_AES_128, false) as AESKey
  key.setKey(Random.nextBytes(16), 0)
  return key
}
