/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

/**
  * Static description of a [[ConfigValue]] for introspection.
  */
private[ciris] sealed abstract class ConfigNode

private[ciris] object ConfigNode {

  /**
    * Value loaded from a source with the specified key,
    * and an optional name of the type of loaded values.
    */
  final case class Key(key: ConfigKey, typeName: Option[String]) extends ConfigNode

  /**
    * Value which is always the specified default value.
    */
  final case class Constant(value: Any) extends ConfigNode

  /**
    * Value which always fails to load.
    */
  case object Failed extends ConfigNode

  /**
    * Value from a source which does not provide a key.
    */
  case object Unknown extends ConfigNode

  /**
    * Value decoded using the specified decoder.
    */
  final case class As(decoder: ConfigDecoder[_, _], node: ConfigNode) extends ConfigNode

  /**
    * Value which uses the specified default if missing.
    */
  final case class Default(value: Any, node: ConfigNode) extends ConfigNode

  /**
    * Value wrapped in `Option`, with `None` as default if missing.
    */
  final case class Optional(node: ConfigNode) extends ConfigNode

  /**
    * Value which might contain sensitive details.
    */
  final case class Secret(node: ConfigNode) extends ConfigNode

  /**
    * Value with the specified description for fields without a description.
    */
  final case class Described(description: String, node: ConfigNode) extends ConfigNode

  /**
    * Value transformed using a function without an inverse.
    */
  final case class Mapped(node: ConfigNode) extends ConfigNode

  /**
    * Value transformed using a function with the specified inverse.
    */
  final case class IMap(inverse: Any => Any, node: ConfigNode) extends ConfigNode

  /**
    * Value which uses later alternatives if earlier are missing.
    */
  final case class Or(nodes: List[ConfigNode]) extends ConfigNode

  /**
    * Value which uses later alternatives if earlier are missing,
    * even when earlier alternatives have been partially loaded.
    */
  final case class Alt(nodes: List[ConfigNode]) extends ConfigNode

  /**
    * Value which is a pair of the specified values, where
    * loading stops at the first error if `sequential`.
    */
  final case class Tupled(left: ConfigNode, right: ConfigNode, sequential: Boolean)
      extends ConfigNode

  /**
    * Value which is a combination of the specified values,
    * where loading stops at the first error if `sequential`.
    */
  final case class Product(nodes: List[ConfigNode], sequential: Boolean) extends ConfigNode

  /**
    * Value which uses the specified value if the condition is `Left`.
    */
  final case class Select(condition: ConfigNode, whenLeft: ConfigNode) extends ConfigNode

  /**
    * Value which uses one of the specified values depending on the condition.
    */
  final case class Cases(condition: ConfigNode, cases: List[(Any, ConfigNode)]) extends ConfigNode

  /**
    * Value loaded using `flatMap`, where any further values
    * depend on the specified value and are not known.
    */
  final case class Dynamic(node: ConfigNode) extends ConfigNode

  def alt(first: ConfigNode, second: ConfigNode): ConfigNode = {
    def nodes(node: ConfigNode): List[ConfigNode] =
      node match {
        case Alt(nodes) => nodes
        case node       => List(node)
      }

    Alt(nodes(first) ++ nodes(second))
  }

  def imap[A, B](inverse: B => A, node: ConfigNode): ConfigNode =
    IMap(inverse.asInstanceOf[Any => Any], node)

  def or(first: ConfigNode, second: ConfigNode): ConfigNode = {
    def nodes(node: ConfigNode): List[ConfigNode] =
      node match {
        case Or(nodes) => nodes
        case node      => List(node)
      }

    Or(nodes(first) ++ nodes(second))
  }

  def product(first: ConfigNode, second: ConfigNode, sequential: Boolean): ConfigNode = {
    def nodes(node: ConfigNode): List[ConfigNode] =
      node match {
        case Product(nodes, `sequential`) => nodes
        case node                         => List(node)
      }

    Product(nodes(first) ++ nodes(second), sequential)
  }

  def fromEntry[A](entry: ConfigEntry[A]): ConfigNode =
    entry match {
      case ConfigEntry.Default(_, value)                => Constant(value)
      case ConfigEntry.Failed(ConfigError.Missing(key)) => Key(key, None)
      case ConfigEntry.Failed(_)                        => Failed
      case ConfigEntry.Loaded(_, Some(key), _)          => Key(key, None)
      case ConfigEntry.Loaded(_, None, _)               => Unknown
    }
}
