/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris.squants

import _root_.squants.time.{Hours, Milliseconds, Minutes, Seconds, Time}
import cats.effect.IO
import ciris._
import munit.CatsEffectSuite

final class SquantsSpec extends CatsEffectSuite {
  test("stringQuantityConfigDecoder.codec") {
    val codec = ConfigDecoder[String, Time].asInstanceOf[ConfigCodec[String, Time]]
    assertEquals(codec.encode(Seconds(1.5)), "1.5 s")
    List[Time](Seconds(1.5), Milliseconds(0.25), Hours(-2.5), Minutes(1e10)).foreach { time =>
      assertEquals(codec.decode(None, codec.encode(time)), Right(time))
    }
  }

  test("stringQuantityConfigDecoder.success") {
    default("1s")
      .as[Time]
      .attempt[IO]
      .map(_.toOption)
      .assertEquals(Time.parseString("1s").toOption)
  }

  test("stringQuantityConfigDecoder.error") {
    default("1")
      .as[Time]
      .attempt[IO]
      .assertEquals {
        Left {
          ConfigError.sensitive(
            "Unable to convert value 1 to Time",
            "Unable to convert value to Time"
          )
        }
      }
  }
}
