/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris.squants

import _root_.squants.time.{Hours, Milliseconds, Minutes, Seconds, Time}
import cats.effect.IO
import ciris._
import weaver.SimpleIOSuite

object SquantsSuite extends SimpleIOSuite {
  pureTest("stringQuantityConfigDecoder.codec") {
    val codec = ConfigDecoder[String, Time].asInstanceOf[ConfigCodec[String, Time]]
    val times = List[Time](Seconds(1.5), Milliseconds(0.25), Hours(-2.5), Minutes(1e10))
    expect.eql("1.5 s", codec.encode(Seconds(1.5))) and
      forEach(times) { time =>
        expect.same(Right(time), codec.decode(None, codec.encode(time)))
      }
  }

  test("stringQuantityConfigDecoder.success") {
    default("1s")
      .as[Time]
      .attempt[IO]
      .map(_.toOption)
      .map(expect.same(Time.parseString("1s").toOption, _))
  }

  test("stringQuantityConfigDecoder.error") {
    default("1")
      .as[Time]
      .attempt[IO]
      .map { result =>
        expect.same(
          Left {
            ConfigError.sensitive(
              "Unable to convert value 1 to Time",
              "Unable to convert value to Time"
            )
          },
          result
        )
      }
  }
}
