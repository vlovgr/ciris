/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import cats.Eq
import cats.laws._
import cats.laws.discipline.{ApplyTests, FlatMapTests, NonEmptyParallelTests}
import cats.laws.discipline.catsLawsIsEqToProp
import cats.syntax.all._
import org.scalacheck.Prop.forAll

final class ConfigValueLawsSpec extends DisciplineSuite with Generators {
  implicit def configValueEq[A](implicit eq: Eq[A]): Eq[ConfigValue[IO, A]] =
    Eq.instance { (v1, v2) =>
      val a1 = v1.to[IO].use(IO.pure).attempt.unsafeRunSync()
      val a2 = v2.to[IO].use(IO.pure).attempt.unsafeRunSync()

      (a1, a2) match {
        case (Left(e1: ConfigException), Left(e2: ConfigException)) => e1 === e2
        case (Right(e1), Right(e2))                                 => e1 === e2
        case (_, _)                                                 => false
      }
    }

  implicit def configValueParEq[A](implicit eq: Eq[A]): Eq[ConfigValue.Par[IO, A]] =
    Eq.by(_.unwrap)

  checkAll(
    "ConfigValue",
    FlatMapTests[ConfigValue[IO, *]].flatMap[String, String, String]
  )

  checkAll(
    "ConfigValue.Par",
    ApplyTests[ConfigValue.Par[IO, *]].apply[String, String, String]
  )

  checkAll(
    "ConfigValue",
    NonEmptyParallelTests[ConfigValue[IO, *]].nonEmptyParallel[String, String]
  )

  property("ConfigValue.select.identity") {
    forAll { (x: ConfigValue[IO, Either[String, String]]) =>
      val lhs = x.select(ConfigValue.default((s: String) => s))
      val rhs = x.map(_.merge).flatMap(ConfigValue.default(_).covary[IO])
      lhs <-> rhs
    }
  }

  property("ConfigValue.select.distributivity") {
    forAll {
      (
        e: Either[String, String],
        f: ConfigValue[IO, String => String],
        g: ConfigValue[IO, String => String]
      ) =>
        val x = ConfigValue.default(e)
        x.select(f *> g) <-> (x.select(f) *> x.select(g))
    }
  }

  property("ConfigValue.select.associativity") {
    forAll {
      (
        x: ConfigValue[IO, Either[String, String]],
        y: ConfigValue[IO, Either[String, String => String]],
        z: ConfigValue[IO, String => String => String]
      ) =>
        val p = x.map(_.map(_.asRight[(String, String)]))
        val q = y.map(e => (a: String) => e.bimap(c => (c, a), f => f(a)))
        val r = z.map(f => (ca: (String, String)) => f(ca._1)(ca._2))
        x.select(y.select(z)) <-> p.select(q).select(r)
    }
  }

  property("ConfigValue.select.flatMap consistency") {
    forAll { (x: ConfigValue[IO, Either[String, String]], f: ConfigValue[IO, String => String]) =>
      val selectM =
        x.flatMap {
          case Left(a)  => f.map(_(a))
          case Right(b) => ConfigValue.default(b).covary[IO]
        }

      x.select(f) <-> selectM
    }
  }

  property("ConfigValue.cases.flatMap consistency") {
    forAll {
      (x: ConfigValue[IO, String], values: List[String], f: String => ConfigValue[IO, String]) =>
        x.cases(values)(f) <-> x.flatMap(f)
    }
  }

  property("ConfigValue.ifS.flatMap consistency") {
    forAll {
      (x: ConfigValue[IO, Boolean], t: ConfigValue[IO, String], e: ConfigValue[IO, String]) =>
        x.ifS(t, e) <-> x.flatMap(if (_) t else e)
    }
  }
}
