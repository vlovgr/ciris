/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.Show
import cats.effect.IO
import cats.syntax.all._
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object UseOnceSecretSuite extends SimpleIOSuite with Checkers {
  implicit val charArrayShow: Show[Array[Char]] =
    Show.show(_.mkString("Array(", ", ", ")"))

  test("UseOnceSecret.nullifies") {
    forall { (value: Array[Char]) =>
      UseOnceSecret[IO](value)
        .flatMap(_.useOnce(_ => IO.unit))
        .flatMap(_ => IO(expect(value.forall(_ == ' '))))
    }
  }

  test("UseOnceSecret.useOnce") {
    forall { (value: Array[Char]) =>
      UseOnceSecret[IO](value)
        .flatMap(_.useOnce(s => IO(expect(s eq value))))
    }
  }

  test("UseOnceSecret.useTwice") {
    forall { (value: Array[Char]) =>
      UseOnceSecret[IO](value)
        .map(_.useOnce(_ => IO.unit))
        .flatMap(use => (use, use).parTupled)
        .attemptNarrow[IllegalStateException]
        .map(result => expect(result.isLeft))
    }
  }
}
