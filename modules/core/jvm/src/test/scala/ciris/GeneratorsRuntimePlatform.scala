/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.Show
import java.nio.charset.{Charset, StandardCharsets}
import java.nio.file.{Path, Paths}
import org.scalacheck.{Arbitrary, Gen}

private[ciris] trait GeneratorsRuntimePlatform {
  val pathGen: Gen[Path] =
    Gen.alphaNumStr.map(Paths.get(_))

  implicit val pathArbitrary: Arbitrary[Path] =
    Arbitrary(pathGen)

  implicit val pathShow: Show[Path] =
    Show.fromToString

  val charsetGen: Gen[Charset] =
    Gen.oneOf(
      StandardCharsets.ISO_8859_1,
      StandardCharsets.US_ASCII,
      StandardCharsets.UTF_8,
      StandardCharsets.UTF_16,
      StandardCharsets.UTF_16BE,
      StandardCharsets.UTF_16LE
    )

  implicit val charsetArbitrary: Arbitrary[Charset] =
    Arbitrary(charsetGen)

  implicit val charsetShow: Show[Charset] =
    Show.fromToString
}
