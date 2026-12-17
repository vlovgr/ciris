import sbt._

object Boilerplate {
  def generate(dir: File): Seq[File] = {
    val file = dir / "ciris" / "ConfigValueTupleSyntax.scala"
    IO.write(file, tupleSyntax)
    Seq(file)
  }

  private val arities: List[Int] =
    (2 to 22).toList

  private def tupleSyntax: String =
    s"""|package ciris
        |
        |import cats.Semigroupal
        |import ciris.ConfigValue.Par
        |
        |private[ciris] trait ConfigValueTupleSyntax {
        |${arities.map(conversion).mkString("\n")}
        |}
        |
        |${arities.map(ops).mkString("\n")}
        |""".stripMargin

  private def types(arity: Int): List[String] =
    (0 until arity).toList.map(n => s"A$n")

  private def tupleType(arity: Int): String =
    types(arity).map(a => s"ConfigValue[F, $a]").mkString("(", ", ", ")")

  private def conversion(arity: Int): String = {
    val typeParams = ("F[_]" :: types(arity)).mkString(", ")
    val opsType = (s"F" :: types(arity)).mkString(s"ConfigValueTuple${arity}Ops[", ", ", "]")
    s"""|  /**
        |    * @group Syntax
        |    */
        |  implicit final def configValueTuple${arity}Ops[$typeParams](
        |    values: ${tupleType(arity)}
        |  ): $opsType =
        |    new ConfigValueTuple${arity}Ops(values)
        |""".stripMargin
  }

  private def ops(arity: Int): String = {
    val typeParams = ("F[_]" :: types(arity)).mkString(", ")
    val tuple = types(arity).mkString("(", ", ", ")")
    val pars = (1 to arity).map(n => s"Par(values._$n)").mkString(", ")
    s"""|private[ciris] final class ConfigValueTuple${arity}Ops[$typeParams](
        |  private val values: ${tupleType(arity)}
        |) extends AnyVal {
        |
        |  /**
        |    * Returns a new [[ConfigValue]] which loads the values like `parMapN`,
        |    * using the inverse function to describe defaults for each value.
        |    */
        |  def parImapN[Z](f: $tuple => Z)(g: Z => $tuple): ConfigValue[F, Z] =
        |    Semigroupal
        |      .imap$arity($pars)(f)(g)(
        |        ConfigValue.configValueParApplicative,
        |        ConfigValue.configValueParApplicative
        |      )
        |      .unwrap
        |}
        |""".stripMargin
  }
}
