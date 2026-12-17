/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import ciris.ConfigCondition.ConfigConditionImpl
import ciris.ConfigField.ConfigFieldImpl
import ciris.internal.uncapitalize
import java.util.regex.Pattern

/**
  * Fields of a configuration, which are known without loading the configuration.
  */
sealed abstract class ConfigFields {

  /**
    * Returns the fields in the order they appear in the configuration.
    */
  def toList: List[ConfigField]

  /**
    * Returns `true` if all fields are known; otherwise `false`,
    * for example when using [[ConfigValue#flatMap]].
    */
  def complete: Boolean

  /**
    * Returns the fields as markdown tables, with one
    * table for each combination of conditions.
    */
  final def renderMarkdown: String =
    ConfigFields.renderMarkdown(toList)
}

private[ciris] object ConfigFields {
  final case class ConfigFieldsImpl(toList: List[ConfigField], complete: Boolean)
      extends ConfigFields {
    override final def toString: String =
      toList.mkString("ConfigFields(", ", ", ")")
  }

  def fromNode(node: ConfigNode): ConfigFields = {
    val walked = walk(node, Context.initial)
    ConfigFieldsImpl(walked.fields.distinct, walked.complete)
  }

  private final case class Pending(value: Any, keys: List[ConfigKey])

  private final case class Rendered(text: String)

  private final case class Context(
    description: Option[String],
    typeName: Option[String],
    default: Option[Pending],
    optional: Boolean,
    secret: Boolean,
    conditions: List[ConfigCondition]
  )

  private object Context {
    val initial: Context =
      Context(
        description = None,
        typeName = None,
        default = None,
        optional = false,
        secret = false,
        conditions = Nil
      )
  }

  private final case class Walked(fields: List[ConfigFieldImpl], complete: Boolean)

  private def walk(node: ConfigNode, context: Context): Walked =
    node match {
      case ConfigNode.Key(key, typeName) =>
        val typed = context.copy(typeName = context.typeName.orElse(typeName))
        Walked(List(field(key, typed)), complete = true)

      case ConfigNode.Constant(_) | ConfigNode.Failed =>
        Walked(Nil, complete = true)

      case ConfigNode.Unknown =>
        Walked(Nil, complete = false)

      case ConfigNode.As(decoder, node) =>
        val typeName = context.typeName.orElse(decoder.typeName)
        walk(
          node,
          context.copy(typeName = typeName, default = mapDefault(context)(encode(decoder, _)))
        )

      case ConfigNode.Default(value, node) =>
        val default = context.default.orElse(Some(Pending(value, keysOf(node))))
        walk(node, context.copy(default = default))

      case ConfigNode.Optional(node) =>
        val default = context.default.flatMap {
          case Pending(None, _)           => None
          case Pending(Some(value), keys) => Some(Pending(value, keys))
          case pending                    => Some(pending)
        }
        walk(node, context.copy(default = default, optional = true))

      case ConfigNode.Secret(node) =>
        walk(node, context.copy(secret = true))

      case ConfigNode.Described(description, node) =>
        walk(node, context.copy(description = Some(description)))

      case ConfigNode.Mapped(node) =>
        grouped(context)(walk(node, _))

      case ConfigNode.IMap(inverse, node) =>
        walk(node, context.copy(typeName = None, default = mapDefault(context)(inverse)))

      case ConfigNode.Or(nodes) =>
        alternatives(nodes, context)

      case ConfigNode.Alt(nodes) =>
        alternatives(nodes, context)

      case ConfigNode.Tupled(left, right) =>
        context.default match {
          case Some(Pending((a, b), keys)) =>
            val inner = context.copy(typeName = None)
            combine(
              List(
                walk(left, inner.copy(default = Some(Pending(a, keys)))),
                walk(right, inner.copy(default = Some(Pending(b, keys))))
              )
            )
          case _ =>
            grouped(context)(context => combine(List(walk(left, context), walk(right, context))))
        }

      case ConfigNode.Product(nodes) =>
        grouped(context)(context => combine(nodes.map(walk(_, context))))

      case ConfigNode.Select(condition, whenLeft) =>
        grouped(context)(select(condition, whenLeft, _))

      case ConfigNode.Cases(condition, cases) =>
        grouped(context)(this.cases(condition, cases, _))

      case ConfigNode.Dynamic(node) =>
        grouped(context)(walk(node, _)).copy(complete = false)
    }

  private def field(key: ConfigKey, context: Context): ConfigFieldImpl = {
    val default = if (context.secret) None else context.default
    ConfigFieldImpl(
      keys = List(key),
      description = context.description,
      typeName = context.typeName,
      defaultValue = default.map(pending => render(pending.value)),
      defaultKeys = default.map(_.keys).getOrElse(Nil),
      optional = context.optional || context.default.isDefined,
      secret = context.secret,
      conditions = context.conditions
    )
  }

  private def mapDefault(context: Context)(f: Any => Any): Option[Pending] =
    if (context.secret) context.default
    else
      context.default.map { pending =>
        pending.value match {
          case Rendered(_) => pending
          case value       => pending.copy(value = f(value))
        }
      }

  private def encode(decoder: ConfigDecoder[_, _], value: Any): Any =
    decoder match {
      case codec: ConfigCodec[_, _] => codec.asInstanceOf[ConfigCodec[Any, Any]].encode(value)
      case _                        => Rendered(render(value))
    }

  private def grouped(context: Context)(f: Context => Walked): Walked = {
    val inner = context.copy(typeName = None)
    context.default match {
      case Some(default) =>
        val walked = f(inner.copy(default = None, optional = true))
        walked.fields match {
          case first :: rest if !first.secret =>
            val value = Some(render(default.value))
            walked.copy(fields =
              first.copy(defaultValue = value, defaultKeys = default.keys) :: rest
            )
          case _ =>
            walked
        }
      case None =>
        f(inner)
    }
  }

  private def alternatives(nodes: List[ConfigNode], context: Context): Walked = {
    val constants = nodes.collect { case ConfigNode.Constant(value) => value }
    val others = nodes.filter {
      case ConfigNode.Constant(_) => false
      case _                      => true
    }

    (constants.lastOption, others) match {
      case (Some(value), _ :: _) =>
        walk(ConfigNode.Default(value, ConfigNode.Or(others)), context)

      case (Some(_), Nil) =>
        Walked(Nil, complete = true)

      case (None, _) =>
        val walked = others.map(walk(_, context))
        val complete = walked.forall(_.complete)
        val single = walked.forall { walked =>
          walked.fields.lengthCompare(1) <= 0 &&
          walked.fields.forall(_.conditions == context.conditions)
        }

        if (single) {
          Walked(merge(walked.flatMap(_.fields), context).toList, complete)
        } else {
          val (_, fields) =
            others.zip(walked).foldLeft((List.empty[ConfigKey], List.empty[ConfigFieldImpl])) {
              case ((missing, fields), (node, walked)) =>
                val next =
                  if (missing.isEmpty) walked.fields
                  else withCondition(walked.fields, context, missingCondition(missing))
                ((missing ++ keysOf(node)).distinct, fields ++ next)
            }

          Walked(fields, complete)
        }
    }
  }

  private def merge(fields: List[ConfigFieldImpl], context: Context): Option[ConfigFieldImpl] =
    if (fields.isEmpty) None
    else {
      val keys = fields.flatMap(_.keys).distinct
      val typeNames = fields.flatMap(_.typeName).distinct
      val secret = fields.exists(_.secret)
      val default = if (secret) None else fields.filter(_.defaultValue.isDefined).lastOption
      Some(
        ConfigFieldImpl(
          keys = keys,
          description = fields.flatMap(_.description).headOption,
          typeName = if (typeNames.isEmpty) None else Some(typeNames.mkString(" or ")),
          defaultValue = default.flatMap(_.defaultValue),
          defaultKeys = default.map(field => (keys ++ field.defaultKeys).distinct).getOrElse(Nil),
          optional = fields.exists(_.optional),
          secret = secret,
          conditions = context.conditions
        )
      )
    }

  private def cases(
    condition: ConfigNode,
    cases: List[(Any, ConfigNode)],
    context: Context
  ): Walked = {
    val walkedCondition = walk(condition, context)
    val walkedCases = cases.map { case (value, node) => (value, walk(node, context)) }

    val groups =
      walkedCases.foldLeft(List.empty[(List[Any], List[ConfigFieldImpl])]) {
        case (groups, (value, walked)) =>
          groups.indexWhere(_._2 == walked.fields) match {
            case -1    => groups :+ ((List(value), walked.fields))
            case index => groups.updated(index, (groups(index)._1 :+ value, walked.fields))
          }
      }

    val fields =
      groups match {
        case List((_, fields)) => fields
        case groups            =>
          val keys = keysOf(condition)
          groups.flatMap { case (values, fields) =>
            withCondition(fields, context, valueCondition(keys, values.map(label(condition, _))))
          }
      }

    val complete =
      walkedCondition.complete && cases.nonEmpty && walkedCases.forall(_._2.complete)

    Walked(walkedCondition.fields ++ fields, complete)
  }

  private def label(condition: ConfigNode, value: Any): String =
    walk(condition, Context.initial.copy(default = Some(Pending(value, Nil)))).fields match {
      case List(field) => field.defaultValue.getOrElse(render(value))
      case _           => render(value)
    }

  private def select(condition: ConfigNode, whenLeft: ConfigNode, context: Context): Walked = {
    val walkedCondition = walk(condition, context)
    val walkedLeft = walk(whenLeft, context)
    val selected = selectedCondition(keysOf(condition))
    val fields = walkedCondition.fields ++ withCondition(walkedLeft.fields, context, selected)
    Walked(fields, walkedCondition.complete && walkedLeft.complete)
  }

  private def combine(walked: List[Walked]): Walked =
    Walked(walked.flatMap(_.fields), walked.forall(_.complete))

  private def withCondition(
    fields: List[ConfigFieldImpl],
    context: Context,
    condition: ConfigCondition
  ): List[ConfigFieldImpl] = {
    val inner = context.conditions.length
    fields.map { field =>
      field.copy(conditions = context.conditions ++ (condition :: field.conditions.drop(inner)))
    }
  }

  private def keysOf(node: ConfigNode): List[ConfigKey] = {
    def go(node: ConfigNode): List[ConfigKey] =
      node match {
        case ConfigNode.Key(key, _)                     => List(key)
        case ConfigNode.Constant(_) | ConfigNode.Failed => Nil
        case ConfigNode.Unknown                         => Nil
        case ConfigNode.As(_, node)                     => go(node)
        case ConfigNode.Default(_, node)                => go(node)
        case ConfigNode.Optional(node)                  => go(node)
        case ConfigNode.Secret(node)                    => go(node)
        case ConfigNode.Described(_, node)              => go(node)
        case ConfigNode.Mapped(node)                    => go(node)
        case ConfigNode.IMap(_, node)                   => go(node)
        case ConfigNode.Or(nodes)                       => nodes.flatMap(go)
        case ConfigNode.Alt(nodes)                      => nodes.flatMap(go)
        case ConfigNode.Tupled(left, right)             => go(left) ++ go(right)
        case ConfigNode.Product(nodes)                  => nodes.flatMap(go)
        case ConfigNode.Select(condition, whenLeft)     => go(condition) ++ go(whenLeft)
        case ConfigNode.Cases(condition, cases) => go(condition) ++ cases.flatMap(c => go(c._2))
        case ConfigNode.Dynamic(node)           => go(node)
      }

    go(node).distinct
  }

  private def valueCondition(keys: List[ConfigKey], values: List[String]): ConfigCondition =
    condition(keys, values) { format =>
      s"${subject(keys, format)} is ${values.map(format.value).mkString(" or ")}"
    }

  private def missingCondition(keys: List[ConfigKey]): ConfigCondition =
    condition(keys, Nil)(missing(keys, _))

  private def selectedCondition(keys: List[ConfigKey]): ConfigCondition =
    condition(keys, Nil)(format => s"selected by ${subject(keys, format)}")

  private def condition(keys: List[ConfigKey], values: List[String])(
    describe: Format => String
  ): ConfigCondition =
    ConfigConditionImpl(keys, values, describe(plain), describe(markdown))

  private def missing(keys: List[ConfigKey], format: Format): String = {
    val verb = if (keys.lengthCompare(1) == 0) "is" else "are"
    s"${describe(keys, format)} $verb missing"
  }

  private def subject(keys: List[ConfigKey], format: Format): String =
    keys match {
      case Nil      => "the value"
      case _ :: Nil => describe(keys, format)
      case keys     => s"the value of ${describe(keys, format)}"
    }

  private def describe(keys: List[ConfigKey], format: Format): String =
    keys.map(key => uncapitalize(format.key(key))) match {
      case init :+ last if init.nonEmpty => s"${init.mkString(", ")} and $last"
      case descriptions                  => descriptions.mkString
    }

  private final case class Format(key: ConfigKey => String, value: String => String)

  private val plain: Format =
    Format(_.description, identity)

  private val markdown: Format =
    Format(markdownKey, code)

  private def render(value: Any): String =
    value match {
      case Rendered(text) => text
      case value          => String.valueOf(value)
    }

  def renderMarkdown(fields: List[ConfigField]): String = {
    val groups =
      fields.foldLeft(List.empty[(List[ConfigCondition], List[ConfigField])]) {
        case (groups, field) =>
          groups.indexWhere(_._1 == field.conditions) match {
            case -1    => groups :+ ((field.conditions, List(field)))
            case index => groups.updated(index, (field.conditions, groups(index)._2 :+ field))
          }
      }

    val (unconditional, conditional) = groups.partition(_._1.isEmpty)

    val (sections, _) =
      (unconditional ++ conditional).foldLeft((List.empty[String], 1)) {
        case ((sections, footnote), (conditions, fields)) =>
          val heading =
            if (conditions.isEmpty) Nil
            else List(s"**When ${conditions.map(_.markdown).mkString(" and ")}**")
          val (table, footnotes) = renderTable(fields, footnote)
          (sections ++ heading ++ (table :: footnotes), footnote + footnotes.length)
      }

    sections.mkString("\n\n")
  }

  private def renderTable(fields: List[ConfigField], first: Int): (String, List[String]) = {
    def split(field: ConfigField): Boolean =
      field.defaultValue.isDefined && field.defaultKeys.toSet != field.keys.toSet

    val splits = fields.filter(split).map(_.defaultKeys).distinct
    val footnotes = splits.zipWithIndex.map { case (keys, index) => (keys, first + index) }.toMap

    val columns =
      List(
        "Key" -> fields.map(field => keysCell(field.keys)),
        "Description" -> fields.map(field => field.description.fold("")(singleLine)),
        "Type" -> fields.map(field => field.typeName.fold("")(typeCell)),
        "Default" -> fields.map { field =>
          val footnote = if (split(field)) footnotes.get(field.defaultKeys) else None
          field.defaultValue.fold("")(code) + footnote.fold("")(superscript)
        },
        "Required" -> fields.map(field => if (field.optional) "" else "Yes"),
        "Secret" -> fields.map(field => if (field.secret) "Yes" else "")
      ).collect {
        case (name, cells) if name == "Key" || cells.exists(_.nonEmpty) =>
          (name, cells.map(escapeCell))
      }

    val widths = columns.map { case (header, cells) => (header :: cells).map(_.length).max }

    def row(cells: List[String]): String =
      cells
        .zip(widths)
        .map { case (cell, width) => cell + " " * (width - cell.length) }
        .mkString("| ", " | ", " |")

    val header = row(columns.map(_._1))
    val separator = widths.map("-" * _).mkString("| ", " | ", " |")
    val rows = fields.indices.toList.map(index => row(columns.map(_._2(index))))
    val table = (header :: separator :: rows).mkString("\n")

    val notes =
      splits.zipWithIndex.map { case (keys, index) =>
        s"${superscript(first + index)} Only when ${missing(keys, markdown)}."
      }

    (table, notes)
  }

  private def keysCell(keys: List[ConfigKey]): String =
    keys.map(markdownKey) match {
      case first :: rest =>
        (first.capitalize :: rest.map(uncapitalize)).mkString(" or ")
      case Nil => ""
    }

  private def markdownKey(key: ConfigKey): String =
    key match {
      case key: ConfigKey.Named =>
        escapeText(key.prefix) + code(key.name) + escapeText(key.suffix)
      case key =>
        escapeText(key.description)
    }

  private def singleLine(text: String): String =
    text.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')

  private def typeCell(typeName: String): String =
    typeName.split(" or ").map(name => code(simpleName(name))).mkString(" or ")

  private def code(value: String): String = {
    val text = value.replace("\r", "\\r").replace("\n", "\\n") match {
      case ""   => "\"\""
      case text => text
    }

    if (text.contains("`")) s"`` $text ``" else s"`$text`"
  }

  private val special: String =
    "\\`*_[]"

  private def escapeText(text: String): String =
    text.map(char => if (special.contains(char)) s"\\$char" else char.toString).mkString

  private def escapeCell(cell: String): String =
    cell.replace("|", "\\|")

  private val qualifiers: Pattern =
    Pattern.compile("\\b(?:[A-Za-z_][\\w$]*\\.)+")

  private def simpleName(typeName: String): String =
    qualifiers.matcher(typeName).replaceAll("")

  private def superscript(footnote: Int): String =
    footnote.toString.map(digit => "⁰¹²³⁴⁵⁶⁷⁸⁹".charAt(digit - '0'))
}
