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
import cats.laws.discipline.{ApplicativeTests, MonadTests, ParallelTests}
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
    MonadTests[ConfigValue[IO, *]].stackUnsafeMonad[String, String, String]
  )

  checkAll(
    "ConfigValue.Par",
    ApplicativeTests[ConfigValue.Par[IO, *]].applicative[String, String, String]
  )

  checkAll(
    "ConfigValue",
    ParallelTests[ConfigValue[IO, *]].parallel[String, String]
  )

  property("ConfigValue.select.identity") {
    forAll { (x: ConfigValue[IO, Either[String, String]]) =>
      x.select(ConfigValue.default((s: String) => s)) <-> x.map(_.merge)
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

  property("ConfigValue.whenS.flatMap consistency") {
    forAll { (x: ConfigValue[IO, Boolean], t: ConfigValue[IO, String]) =>
      x.whenS(t) <-> x.flatMap(if (_) t.map(_.some) else ConfigValue.default(none[String]))
    }
  }

  property("ConfigValue.imap.map consistency") {
    forAll { (x: ConfigValue[IO, String], f: String => String, g: String => String) =>
      x.imap(f)(g) <-> x.map(f)
    }
  }

  property("ConfigValue.evalImap.evalMap consistency") {
    forAll { (x: ConfigValue[IO, String], f: String => String, g: String => String) =>
      x.evalImap(s => IO.pure(f(s)))(g) <-> x.evalMap(s => IO.pure(f(s)))
    }
  }

  property("ConfigValue.parImapN.parMapN consistency") {
    forAll { (x: ConfigValue[IO, String], y: ConfigValue[IO, String]) =>
      (x, y).parImapN(_ ++ _)(s => (s, s)) <-> (x, y).parMapN(_ ++ _)
    }
  }

  property("ConfigValue.parImapN.3.parMapN consistency") {
    forAll { (x: ConfigValue[IO, String], y: ConfigValue[IO, String], z: ConfigValue[IO, String]) =>
      (x, y, z).parImapN(_ ++ _ ++ _)(s => (s, s, s)) <-> (x, y, z).parMapN(_ ++ _ ++ _)
    }
  }
}
