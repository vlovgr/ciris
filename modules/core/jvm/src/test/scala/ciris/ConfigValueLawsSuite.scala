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
import cats.syntax.all._
import weaver.Expectations
import weaver.SimpleIOSuite
import weaver.discipline.Discipline
import weaver.scalacheck.Checkers

object ConfigValueLawsSuite extends SimpleIOSuite with Checkers with Discipline with Generators {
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

  def law[A](isEq: IsEq[A])(implicit eq: Eq[A]): Expectations =
    expect(eq.eqv(isEq.lhs, isEq.rhs))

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

  test("ConfigValue.select.identity") {
    forall { (x: ConfigValue[IO, Either[String, String]]) =>
      law(x.select(ConfigValue.default((s: String) => s)) <-> x.map(_.merge))
    }
  }

  test("ConfigValue.select.distributivity") {
    forall {
      (
        e: Either[String, String],
        f: ConfigValue[IO, String => String],
        g: ConfigValue[IO, String => String]
      ) =>
        val x = ConfigValue.default(e)
        law(x.select(f *> g) <-> (x.select(f) *> x.select(g)))
    }
  }

  test("ConfigValue.select.associativity") {
    forall {
      (
        x: ConfigValue[IO, Either[String, String]],
        y: ConfigValue[IO, Either[String, String => String]],
        z: ConfigValue[IO, String => String => String]
      ) =>
        val p = x.map(_.map(_.asRight[(String, String)]))
        val q = y.map(e => (a: String) => e.bimap(c => (c, a), f => f(a)))
        val r = z.map(f => (ca: (String, String)) => f(ca._1)(ca._2))
        law(x.select(y.select(z)) <-> p.select(q).select(r))
    }
  }

  test("ConfigValue.select.flatMap consistency") {
    forall { (x: ConfigValue[IO, Either[String, String]], f: ConfigValue[IO, String => String]) =>
      val selectM =
        x.flatMap {
          case Left(a)  => f.map(_(a))
          case Right(b) => ConfigValue.default(b).covary[IO]
        }

      law(x.select(f) <-> selectM)
    }
  }

  test("ConfigValue.cases.flatMap consistency") {
    forall {
      (x: ConfigValue[IO, String], values: List[String], f: String => ConfigValue[IO, String]) =>
        law(x.cases(values)(f) <-> x.flatMap(f))
    }
  }

  test("ConfigValue.ifS.flatMap consistency") {
    forall {
      (x: ConfigValue[IO, Boolean], t: ConfigValue[IO, String], e: ConfigValue[IO, String]) =>
        law(x.ifS(t, e) <-> x.flatMap(if (_) t else e))
    }
  }

  test("ConfigValue.whenS.flatMap consistency") {
    forall { (x: ConfigValue[IO, Boolean], t: ConfigValue[IO, String]) =>
      law(x.whenS(t) <-> x.flatMap(if (_) t.map(_.some) else ConfigValue.default(none[String])))
    }
  }

  test("ConfigValue.imap.map consistency") {
    forall { (x: ConfigValue[IO, String], f: String => String, g: String => String) =>
      law(x.imap(f)(g) <-> x.map(f))
    }
  }

  test("ConfigValue.evalImap.evalMap consistency") {
    forall { (x: ConfigValue[IO, String], f: String => String, g: String => String) =>
      law(x.evalImap(s => IO.pure(f(s)))(g) <-> x.evalMap(s => IO.pure(f(s))))
    }
  }

  test("ConfigValue.parImapN.parMapN consistency") {
    forall { (x: ConfigValue[IO, String], y: ConfigValue[IO, String]) =>
      law((x, y).parImapN(_ ++ _)(s => (s, s)) <-> (x, y).parMapN(_ ++ _))
    }
  }

  test("ConfigValue.parImapN.3.parMapN consistency") {
    forall { (x: ConfigValue[IO, String], y: ConfigValue[IO, String], z: ConfigValue[IO, String]) =>
      law((x, y, z).parImapN(_ ++ _ ++ _)(s => (s, s, s)) <-> (x, y, z).parMapN(_ ++ _ ++ _))
    }
  }
}
