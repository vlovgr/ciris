/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import ciris.ConfigCondition.ConfigConditionImpl
import ciris.ConfigDefault.ConfigDefaultImpl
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
    * Returns the fields as markdown tables, with
    * a table for each combination of conditions.
    */
  final def renderMarkdown: String =
    ConfigFields.renderMarkdown(toList)

  /**
    * Returns the environment variables as
    * a `.env` file, using default values.
    */
  final def renderEnvFile: String =
    ConfigFields.renderEnvFile(toList)

  /**
    * Returns the environment variables as a Kubernetes
    * `ConfigMap` with the specified name.
    */
  final def renderConfigMap(name: String): String =
    ConfigFields.renderConfigMap(toList, name)

  /**
    * Returns the system properties as a properties
    * file, using default values.
    */
  final def renderProperties: String =
    ConfigFields.renderProperties(toList)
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

  private final case class Pending(
    value: Any,
    keys: List[ConfigKey],
    conditions: List[ConfigCondition] = Nil,
    combined: Boolean = false
  )

  private final case class Rendered(text: String)

  private case object Absent

  private final case class Context(
    description: Option[String],
    typeName: Option[String],
    default: Option[Pending],
    secret: Boolean,
    conditions: List[ConfigCondition]
  )

  private object Context {
    val initial: Context =
      Context(
        description = None,
        typeName = None,
        default = None,
        secret = false,
        conditions = Nil
      )
  }

  private final case class Walked(fields: List[ConfigFieldImpl], complete: Boolean)

  private def walk(
    node: ConfigNode,
    context: Context,
    root: Pending => Pending = identity
  ): Walked =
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
        val decoded = context.copy(typeName = typeName, secret = context.secret || decoder.secret)
        walk(node, decoded.copy(default = mapDefault(decoded)(encode(decoder, _))), root)

      case ConfigNode.Default(value, node) =>
        val default = context.default.orElse(Some(root(Pending(value, keysOf(node)))))
        walk(node, context.copy(default = default))

      case ConfigNode.Optional(node) =>
        val default =
          context.default match {
            case Some(pending @ Pending(Some(value), _, _, _)) => pending.copy(value = value)
            case Some(pending @ Pending(None, _, _, _))        => pending.copy(value = Absent)
            case Some(pending)                                 => pending
            case None                                          => Pending(Absent, keysOf(node))
          }
        walk(node, context.copy(default = Some(default)))

      case ConfigNode.Secret(node) =>
        walk(node, context.copy(secret = true), root)

      case ConfigNode.Described(description, node) =>
        walk(node, context.copy(description = Some(description)), root)

      case ConfigNode.Mapped(node) =>
        grouped(context, combined = false)(walk(node, _, root))

      case ConfigNode.IMap(inverse, node) =>
        walk(node, context.copy(typeName = None, default = mapDefault(context)(inverse)), root)

      case ConfigNode.Or(nodes) =>
        alternatives(nodes, context, skipPartial = false, root)

      case ConfigNode.Alt(nodes) =>
        alternatives(nodes, context, skipPartial = true, root)

      case ConfigNode.Tupled(left, right, sequential) =>
        context.default match {
          case Some(pending @ Pending((a, b), _, _, _)) =>
            val inner = context.copy(typeName = None)
            val conditions = splitConditions(List(left, right), sequential).getOrElse(Nil)
            val split =
              pending.copy(
                conditions = (pending.conditions ++ conditions).distinct,
                combined = false
              )
            combine(
              List(
                part(left, inner, split.copy(value = a)),
                part(right, inner, split.copy(value = b))
              )
            )
          case _ =>
            grouped(context, combined = false)(components(List(left, right), _, root))
        }

      case ConfigNode.Product(nodes, _) =>
        grouped(context, combined = false)(components(nodes, _, root))

      case ConfigNode.Select(condition, whenLeft) =>
        grouped(context, combined = true)(select(condition, whenLeft, _))

      case ConfigNode.Cases(condition, cases) =>
        grouped(context, combined = true)(this.cases(condition, cases, _))

      case ConfigNode.Dynamic(node) =>
        grouped(context, combined = true)(walk(node, _)).copy(complete = false)
    }

  private def field(key: ConfigKey, context: Context): ConfigFieldImpl =
    ConfigFieldImpl(
      keys = List(key),
      description = context.description,
      typeName = context.typeName,
      defaults = context.default.map(defaultOf(_, context.secret)).toList,
      secret = context.secret,
      conditions = context.conditions,
      combinedAlternative = false
    )

  private def defaultOf(pending: Pending, secret: Boolean): ConfigDefaultImpl =
    ConfigDefaultImpl(
      value = if (secret) None else text(pending.value),
      redacted = secret && pending.value != Absent,
      encoded = !secret && encoded(pending.value),
      combined = pending.combined,
      keys = pending.keys,
      conditions = pending.conditions
    )

  private def withDefault(
    defaults: List[ConfigDefaultImpl],
    default: ConfigDefaultImpl
  ): List[ConfigDefaultImpl] = {
    val (shadowed, kept) = defaults.partition(shadows(default, _))
    val conditions =
      shadowed.reverse.collectFirst {
        case earlier if earlier.keys.forall(default.keys.contains) => earlier.conditions
      }
    if (default.conditions.nonEmpty) kept :+ default
    else kept :+ default.copy(conditions = conditions.getOrElse(Nil))
  }

  private def shadows(default: ConfigDefaultImpl, earlier: ConfigDefaultImpl): Boolean =
    if (default.conditions.isEmpty) default.keys.forall(earlier.keys.contains)
    else {
      val clauses =
        if (earlier.conditions.isEmpty) List(List(earlier.keys))
        else earlier.conditions.map(missingGroups)
      default.conditions.forall(condition => clauses.exists(holds(condition, _)))
    }

  private def missingGroups(condition: ConfigCondition): List[List[ConfigKey]] =
    condition match {
      case condition: ConfigConditionImpl => condition.missing
    }

  private def holds(condition: ConfigCondition, groups: List[List[ConfigKey]]): Boolean =
    groups.nonEmpty && groups.forall { keys =>
      missingGroups(condition).exists(_.forall(keys.contains))
    }

  private def components(
    nodes: List[ConfigNode],
    context: Context,
    root: Pending => Pending
  ): Walked =
    combine(nodes.zipWithIndex.map { case (node, index) =>
      val siblings = nodes.patch(index, Nil, 1)
      val constant = siblings.forall(sibling => keysOf(sibling).isEmpty && defaulted(sibling))
      walk(node, context, if (constant) root else identity)
    })

  private def part(node: ConfigNode, context: Context, pending: Pending): Walked = {
    val own = walk(node, context.copy(default = None))
    val walked = walk(node, context.copy(default = Some(pending)))
    val default = defaultOf(pending, context.secret)
    val fields =
      own.fields.zip(walked.fields).map { case (own, field) =>
        val kept = own.defaults.filterNot(shadows(default, _))
        field.copy(defaults = kept ++ field.defaults.filterNot(own.defaults.contains))
      }
    walked.copy(fields = fields)
  }

  private def mapDefault(context: Context)(f: Any => Any): Option[Pending] =
    if (context.secret) context.default
    else
      context.default.map { pending =>
        pending.value match {
          case Rendered(_) | Absent => pending
          case value                => pending.copy(value = f(value))
        }
      }

  private def encode(decoder: ConfigDecoder[_, _], value: Any): Any =
    decoder match {
      case codec: ConfigCodec[_, _] => codec.asInstanceOf[ConfigCodec[Any, Any]].encode(value)
      case _                        => Rendered(render(value))
    }

  private def grouped(context: Context, combined: Boolean)(f: Context => Walked): Walked = {
    val inner = context.copy(typeName = None)
    context.default match {
      case Some(pending) =>
        val walked = f(inner.copy(default = None))
        walked.fields match {
          case first :: rest =>
            val default =
              defaultOf(pending, walked.fields.exists(_.secret))
                .copy(encoded = false, combined = pending.combined || combined || rest.nonEmpty)
            val shared = default.copy(value = None, redacted = false)
            val grouped = first.copy(defaults = withDefault(first.defaults, default))
            val others =
              rest.map { field =>
                if (!shares(default, field, context)) field
                else field.copy(defaults = withDefault(field.defaults, shared))
              }
            walked.copy(fields = grouped :: others)
          case Nil =>
            walked
        }
      case None =>
        f(inner)
    }
  }

  private def alternatives(
    nodes: List[ConfigNode],
    context: Context,
    skipPartial: Boolean,
    root: Pending => Pending
  ): Walked = {
    val constants = nodes.collect { case ConfigNode.Constant(value) => value }
    val others = withoutConstants(nodes)
    val constant =
      constants.lastOption.filterNot { _ =>
        nodes.drop(nodes.lastIndexWhere(isConstant) + 1).exists { node =>
          overrides(node, walk(node, context.copy(default = None)))
        }
      }

    (constant, others) match {
      case (Some(value), _ :: _) =>
        val node = if (skipPartial) ConfigNode.Alt(others) else ConfigNode.Or(others)
        val conditions = if (skipPartial) constantConditions(others) else Nil
        val default =
          context.default match {
            case Some(pending) =>
              pending.copy(conditions = (pending.conditions ++ conditions).distinct)
            case None =>
              root(Pending(value, keysOf(node), conditions))
          }
        walk(node, context.copy(default = Some(default)))

      case (Some(_), Nil) =>
        Walked(Nil, complete = true)

      case (None, _) =>
        val own = others.map(walk(_, context.copy(default = None)))
        val complete = own.forall(_.complete)
        lazy val merged =
          if (context.default.nonEmpty) others.map(walk(_, context, withoutValue))
          else
            own.lastIndexWhere(_.fields.exists(_.defaults.nonEmpty)) match {
              case -1    => own
              case index => own.updated(index, walk(others(index), context, root))
            }

        if (single(own, context) && mergeable(others, merged, context)) {
          Walked(merge(merged.flatMap(_.fields), context).toList, complete)
        } else {
          val described = context.copy(default = context.default.map(_.copy(combined = true)))
          val overriding = others.zip(own).map { case (node, own) => overrides(node, own) }
          val overridden = (index: Int) => overriding.drop(index + 1).contains(true)
          val earlier =
            if (context.default.nonEmpty) None
            else others.indices.dropRight(1).reverse.find(overriding).filterNot(overridden)
          val walked =
            if (context.default.nonEmpty) others.map(walk(_, described, withoutValue))
            else
              others.indices.toList.map { index =>
                if (earlier.contains(index))
                  walk(
                    others(index),
                    context,
                    laterDefault(others, index, skipPartial).andThen(root)
                  )
                else if (overridden(index)) walk(others(index), context, withoutValue)
                else if (overriding(index)) walk(others(index), context, root)
                else own(index)
              }
          val conditions =
            if (skipPartial)
              others.map(unloadedConditions).inits.toList.reverse.map(_.flatten).map(conjunction)
            else
              others
                .scanLeft(List.empty[ConfigKey])((keys, node) => (keys ++ keysOf(node)).distinct)
                .map(keys => if (keys.isEmpty) Nil else List(missingCondition(keys)))

          val last = walked.length - 1
          val fields =
            conditions.zip(walked.zip(own)).zipWithIndex.flatMap {
              case ((when, (alternative, own)), index) =>
                val next = withConditions(alternative.fields, context, when)
                val combined = context.default.isEmpty && next.lengthCompare(1) > 0
                val marked = if (combined) next.map(_.copy(combinedAlternative = true)) else next
                val default =
                  if (index < last) Some(alternativeDefault(others(index), marked, skipPartial))
                  else
                    earlier.map { earlier =>
                      val secret = walked(earlier).fields.exists(_.secret)
                      earlierDefault(others(earlier), others(index), secret, skipPartial, root)
                    }
                val eligible =
                  if (index == last) own.fields.map(!_.optional)
                  else
                    (if (context.default.isEmpty) alternative.fields else own.fields)
                      .map(!unconditional(_))
                val fallbacks =
                  default.fold(marked)(
                    fallback(_, marked, eligible, own.fields, context, skipPartial)
                  )
                if (!skipPartial || index == last) fallbacks
                else
                  fallbacks.zip(eligible).map {
                    case (field, true)  => optionalAlternative(field)
                    case (field, false) => field
                  }
            }

          Walked(fields, complete)
        }
    }
  }

  private val withoutValue: Pending => Pending =
    _.copy(value = Absent)

  private def laterDefault(
    others: List[ConfigNode],
    index: Int,
    skipPartial: Boolean
  ): Pending => Pending = {
    val later = others.drop(index + 1)
    val keys = (keysOf(others(index)) ++ later.flatMap(keysOf)).distinct
    val laterConditions =
      if (skipPartial) later.flatMap(unloadedConditions)
      else List(missingCondition(later.flatMap(keysOf).distinct))
    val (laterKeys, conditions) =
      conjunction(missingCondition(keysOf(others(index))) :: laterConditions) match {
        case List(all) if allMissing(all) =>
          (missingGroups(all).flatten, Nil)
        case conditions => (keys, conditions)
      }

    pending =>
      if (pending.conditions.isEmpty)
        pending.copy(
          keys = (laterKeys ++ pending.keys).distinct,
          conditions = conditions,
          combined = true
        )
      else
        pending.copy(
          keys = (keys ++ pending.keys).distinct,
          conditions = conjunction(pending.conditions ++ laterConditions),
          combined = true
        )
  }

  private def earlierDefault(
    node: ConfigNode,
    last: ConfigNode,
    secret: Boolean,
    skipPartial: Boolean,
    root: Pending => Pending
  ): ConfigDefaultImpl = {
    val keys = keysOf(node)
    val unloaded = unloadedConditions(node)
    val implied = keys.forall(key => unloaded.exists(missingGroups(_).forall(_.contains(key))))
    val missing = if (skipPartial && !implied) List(missingCondition(keys)) else Nil
    val lastKeys = keysOf(last)
    val unloadedLast = unloadedConditions(last)
    val others = unloadedLast.filterNot(missingGroups(_) == List(lastKeys))
    val conditions =
      if (!skipPartial || (missing.isEmpty && others.isEmpty)) Nil
      else conjunction(missing ++ unloadedLast)
    val value = topDefault(node).getOrElse(Absent)
    defaultOf(root(Pending(value, lastKeys, conditions, combined = true)), secret)
      .copy(encoded = false)
  }

  private def alternativeDefault(
    node: ConfigNode,
    fields: List[ConfigFieldImpl],
    skipPartial: Boolean
  ): ConfigDefaultImpl =
    ConfigDefaultImpl(
      value = None,
      redacted = false,
      encoded = false,
      combined = fields.lengthCompare(1) > 0,
      keys = keysOf(node),
      conditions = if (skipPartial) unloadedConditions(node) else Nil
    )

  private def fallback(
    default: ConfigDefaultImpl,
    fields: List[ConfigFieldImpl],
    eligible: List[Boolean],
    own: List[ConfigFieldImpl],
    context: Context,
    skipPartial: Boolean
  ): List[ConfigFieldImpl] = {
    val secret = fields.exists(_.secret)
    val shown =
      default.copy(
        value = if (secret) None else default.value,
        redacted = default.redacted || (secret && default.value.isDefined)
      )
    val shared = shown.copy(value = None, redacted = false)

    val missing =
      own.zip(eligible).map { case (field, eligible) =>
        eligible && (skipPartial || shares(shown, field, context))
      }
    val first = missing.indexOf(true)

    fields.zip(missing).zipWithIndex.map {
      case ((field, true), index) =>
        field.copy(defaults = (if (index == first) shown else shared) :: field.defaults)
      case ((field, false), _) =>
        field
    }
  }

  private def optionalAlternative(field: ConfigFieldImpl): ConfigFieldImpl =
    field.defaults match {
      case default :: defaults if !unconditional(field) =>
        val own = default.copy(combined = false, keys = field.keys, conditions = Nil)
        field.copy(defaults = own :: defaults)
      case _ =>
        field
    }

  private def unconditional(field: ConfigFieldImpl): Boolean = {
    val clauses = missingWhen(field)
    field.defaults.exists { default =>
      val conditions =
        if (default.conditions.isEmpty) List(missingCondition(default.keys))
        else default.conditions
      conditions.forall(holds(_, clauses))
    }
  }

  private def shares(
    default: ConfigDefaultImpl,
    field: ConfigFieldImpl,
    context: Context
  ): Boolean =
    field.keys.exists(default.keys.contains) ||
      field.conditions.drop(context.conditions.length).forall { condition =>
        missingGroups(condition).nonEmpty || !condition.keys.exists(default.keys.contains)
      }

  private def withoutConstants(nodes: List[ConfigNode]): List[ConfigNode] =
    nodes.filterNot(isConstant)

  private def isConstant(node: ConfigNode): Boolean =
    node match {
      case ConfigNode.Constant(_) => true
      case _                      => false
    }

  private def overrides(node: ConfigNode, own: Walked): Boolean =
    defaulted(node) && own.fields.forall(_.optional)

  private def constantConditions(others: List[ConfigNode]): List[ConfigCondition] =
    if (single(others.map(walk(_, Context.initial)), Context.initial)) Nil
    else conjunction(others.flatMap(unloadedConditions))

  private def splitConditions(
    nodes: List[ConfigNode],
    sequential: Boolean
  ): Option[List[ConfigCondition]] = {
    val loaded = if (sequential) untilRequired(nodes) else nodes
    val parts = loaded.map(node => (node, partConditions(node)))
    if (parts.forall(_._2.isEmpty)) None
    else
      Some(parts.flatMap {
        case (_, Some(conditions)) => conditions
        case (node, None)          =>
          keysOf(node) match {
            case Nil  => Nil
            case keys => List(missingCondition(keys))
          }
      })
  }

  private def untilRequired(nodes: List[ConfigNode]): List[ConfigNode] = {
    val (optional, rest) = nodes.span(node => keysOf(node).isEmpty || defaulted(node))
    optional ++ rest.take(1)
  }

  private def partConditions(node: ConfigNode): Option[List[ConfigCondition]] =
    node match {
      case ConfigNode.As(_, node)                     => partConditions(node)
      case ConfigNode.Default(_, node)                => partConditions(node)
      case ConfigNode.Optional(node)                  => partConditions(node)
      case ConfigNode.Secret(node)                    => partConditions(node)
      case ConfigNode.Described(_, node)              => partConditions(node)
      case ConfigNode.Mapped(node)                    => partConditions(node)
      case ConfigNode.IMap(_, node)                   => partConditions(node)
      case ConfigNode.Tupled(left, right, sequential) =>
        splitConditions(List(left, right), sequential)
      case ConfigNode.Product(nodes, sequential) => splitConditions(nodes, sequential)
      case ConfigNode.Or(nodes)  => splitConditions(withoutConstants(nodes), sequential = false)
      case ConfigNode.Alt(nodes) =>
        val others = withoutConstants(nodes)
        if (others.lengthCompare(nodes.length) == 0) None
        else Some(constantConditions(others)).filter(_.nonEmpty)
      case _ => None
    }

  private def single(walked: List[Walked], context: Context): Boolean =
    walked.forall { walked =>
      walked.fields.lengthCompare(1) <= 0 &&
      walked.fields.forall(_.conditions == context.conditions)
    }

  private def mergeable(
    others: List[ConfigNode],
    walked: List[Walked],
    context: Context
  ): Boolean = {
    def consistent(alternatives: List[Walked]): Boolean =
      alternatives
        .flatMap(_.fields)
        .map(_.defaults.lastOption.map(default => (default.value, default.encoded)))
        .distinct
        .lengthCompare(1) <= 0

    val index = walked.lastIndexWhere(_.fields.exists(_.defaults.nonEmpty))
    if (walked.exists(_.fields.exists(_.secret))) true
    else if (context.default.nonEmpty) consistent(walked)
    else if (index < 0 || !walked(index).fields.exists(_.defaults.exists(_.value.isDefined))) true
    else
      topDefault(others(index)).exists { value =>
        consistent(others.map(walk(_, context.copy(default = Some(Pending(value, Nil))))))
      }
  }

  private def topDefault(node: ConfigNode): Option[Any] =
    node match {
      case ConfigNode.Default(value, _)  => Some(value)
      case ConfigNode.Constant(value)    => Some(value)
      case ConfigNode.Described(_, node) => topDefault(node)
      case ConfigNode.Secret(node)       => topDefault(node)
      case ConfigNode.Or(nodes)          => nodes.reverse.find(defaulted).flatMap(topDefault)
      case _                             => None
    }

  private def unloadedConditions(node: ConfigNode): List[ConfigCondition] =
    withoutDefault(node) match {
      case ConfigNode.Or(nodes) =>
        orConditions(nodes)
      case ConfigNode.Alt(nodes) =>
        conjunction(nodes.flatMap(unloadedConditions))
      case node =>
        val required =
          walk(node, Context.initial).fields.filterNot(_.optional).flatMap(missingWhen).distinct

        if (required.nonEmpty) List(anyMissingCondition(required))
        else
          keysOf(node) match {
            case Nil  => Nil
            case keys => List(missingCondition(keys))
          }
    }

  private def orConditions(nodes: List[ConfigNode]): List[ConfigCondition] = {
    val partial = nodes.dropRight(1).map(partiallyLoaded) :+ false
    val earlier =
      nodes.zip(partial).scanLeft(List.empty[ConfigKey]) {
        case (keys, (node, true)) => (keys ++ keysOf(node)).distinct
        case (keys, _)            => keys
      }
    val qualified =
      nodes.zip(earlier).flatMap { case (node, keys) =>
        unloadedConditions(node).map(qualify(_, keys))
      }
    val exclusive =
      if (partial.count(identity) == 1) onlyPartial(nodes, partial.indexOf(true)) else None

    exclusive.getOrElse(conjunction(qualified))
  }

  private def onlyPartial(nodes: List[ConfigNode], index: Int): Option[List[ConfigCondition]] = {
    val node = nodes(index)
    val keys = keysOf(node)
    val parallel = unloadedConditions(node) == List(anyMissingCondition(keys.map(List(_))))
    conjunction(nodes.drop(index + 1).flatMap(unloadedConditions)) match {
      case List(rest) if parallel && allMissing(rest) =>
        val before = nodes.take(index).flatMap(unloadedConditions)
        Some(conjunction(before :+ partialCondition(keys, missingGroups(rest).flatten)))
      case _ =>
        None
    }
  }

  private def partiallyLoaded(node: ConfigNode): Boolean = {
    val fields = walk(node, Context.initial).fields
    val keys = keysOf(node)
    fields.lengthCompare(1) > 0 && fields.forall(_.conditions.isEmpty) &&
    clauses(unloadedConditions(node)).exists(group => !keys.forall(group.contains))
  }

  private def qualify(condition: ConfigCondition, keys: List[ConfigKey]): ConfigCondition =
    condition match {
      case condition: ConfigConditionImpl if keys.nonEmpty && !condition.qualified =>
        val groups = condition.missing
        val separator =
          if (groups.lengthCompare(1) > 0 && groups.exists(_.lengthCompare(1) > 0)) ", if"
          else " if"
        condition.copy(
          keys = (condition.keys ++ keys).distinct,
          description = s"${condition.description}$separator ${missing(keys, plain)}",
          markdown = s"${condition.markdown}$separator ${missing(keys, markdown)}",
          qualified = true
        )
      case condition =>
        condition
    }

  private def missingWhen(field: ConfigField): List[List[ConfigKey]] =
    clauses(field.conditions).map(group => (group ++ field.keys).distinct)

  private def clauses(conditions: List[ConfigCondition]): List[List[ConfigKey]] =
    conditions.foldLeft(List(List.empty[ConfigKey])) { (groups, condition) =>
      missingGroups(condition) match {
        case Nil     => groups
        case missing => for (group <- groups; keys <- missing) yield group ++ keys
      }
    }

  private def conjunction(conditions: List[ConfigCondition]): List[ConfigCondition] = {
    val keys = conditions.filter(allMissing).flatMap(missingGroups).flatten.distinct
    val (before, after) = conditions.distinct.span(!allMissing(_))
    val merged = if (keys.isEmpty) Nil else List(missingCondition(keys))
    before ++ merged ++ after.filterNot(allMissing)
  }

  private def mergeAdjacent(conditions: List[ConfigCondition]): List[ConfigCondition] =
    conditions.foldRight(List.empty[ConfigCondition]) {
      case (condition, next :: rest) if allMissing(condition) && allMissing(next) =>
        missingCondition((missingGroups(condition) ++ missingGroups(next)).flatten.distinct) :: rest
      case (condition, rest) =>
        condition :: rest
    }

  private def allMissing(condition: ConfigCondition): Boolean =
    condition match {
      case condition: ConfigConditionImpl =>
        condition.missing.lengthCompare(1) == 0 && !condition.qualified
    }

  private def keyConjunction(node: ConfigNode): String =
    if (keyAlternatives(node)) "or" else "and"

  private def keyAlternatives(node: ConfigNode): Boolean =
    withoutDefault(node) match {
      case ConfigNode.Or(nodes)  => nodes.forall(keyAlternatives)
      case ConfigNode.Alt(nodes) => nodes.forall(keyAlternatives)
      case node                  => keysOf(node).lengthCompare(1) <= 0
    }

  private def withoutDefault(node: ConfigNode): ConfigNode =
    node match {
      case ConfigNode.As(_, node)        => withoutDefault(node)
      case ConfigNode.Default(_, node)   => withoutDefault(node)
      case ConfigNode.Optional(node)     => withoutDefault(node)
      case ConfigNode.Secret(node)       => withoutDefault(node)
      case ConfigNode.Described(_, node) => withoutDefault(node)
      case ConfigNode.Mapped(node)       => withoutDefault(node)
      case ConfigNode.IMap(_, node)      => withoutDefault(node)
      case node                          => node
    }

  private def merge(fields: List[ConfigFieldImpl], context: Context): Option[ConfigFieldImpl] =
    if (fields.isEmpty) None
    else {
      val keys = fields.flatMap(_.keys).distinct
      val keyTypeNames =
        fields.flatMap { field =>
          field.typeName.map(_.split(" or ").toList) match {
            case Some(name :: Nil) => field.keys.map(_ => Some(name))
            case Some(names) if names.lengthCompare(field.keys.length) == 0 => names.map(Some(_))
            case _ => field.keys.map(_ => None)
          }
        }
      val aligned =
        keyTypeNames.lengthCompare(keys.length) == 0 && keyTypeNames.forall(_.isDefined) &&
          keyTypeNames.distinct.lengthCompare(1) > 0
      val typeNames = if (aligned) keyTypeNames.flatten else fields.flatMap(_.typeName).distinct
      val secret = fields.exists(_.secret)
      val defaults = fields.map(_.defaults).filter(_.nonEmpty).lastOption.getOrElse(Nil)
      Some(
        ConfigFieldImpl(
          keys = keys,
          description = fields.flatMap(_.description).headOption,
          typeName = if (typeNames.isEmpty) None else Some(typeNames.mkString(" or ")),
          defaults = defaults.map { default =>
            default.copy(
              value = if (secret) None else default.value,
              redacted = default.redacted || (secret && default.value.isDefined),
              encoded = !secret && default.encoded,
              keys = (keys ++ default.keys).distinct
            )
          },
          secret = secret,
          conditions = context.conditions,
          combinedAlternative = fields.exists(_.combinedAlternative)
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
          val conjunction = keyConjunction(condition)
          groups.flatMap { case (values, fields) =>
            val labels = values.map(label(condition, _))
            val when =
              if (labels.forall(_.isEmpty)) missingCondition(keys)
              else valueCondition(keys, conjunction, labels.flatten, labels.contains(None))
            withConditions(fields, context, List(when))
          }
      }

    val complete =
      walkedCondition.complete && cases.nonEmpty && walkedCases.forall(_._2.complete)

    Walked(walkedCondition.fields ++ fields, complete)
  }

  private def label(condition: ConfigNode, value: Any): Option[String] = {
    val fields = walk(condition, Context.initial.copy(default = Some(Pending(value, Nil)))).fields
    val absent =
      fields.nonEmpty && fields.forall {
        _.defaults.lastOption.exists(default => default.value.isEmpty && !default.redacted)
      }

    fields match {
      case _ if absent => None
      case List(field) => Some(field.defaults.lastOption.flatMap(_.value).getOrElse(render(value)))
      case _           => Some(render(value))
    }
  }

  private def select(condition: ConfigNode, whenLeft: ConfigNode, context: Context): Walked = {
    val walkedCondition = walk(condition, context)
    val walkedLeft = walk(whenLeft, context)
    val selected = selectedCondition(keysOf(condition), keyConjunction(condition))
    val fields =
      walkedCondition.fields ++ withConditions(walkedLeft.fields, context, List(selected))
    Walked(fields, walkedCondition.complete && walkedLeft.complete)
  }

  private def combine(walked: List[Walked]): Walked =
    Walked(walked.flatMap(_.fields), walked.forall(_.complete))

  private def withConditions(
    fields: List[ConfigFieldImpl],
    context: Context,
    conditions: List[ConfigCondition]
  ): List[ConfigFieldImpl] = {
    val inner = context.conditions.length
    fields.map { field =>
      field.copy(conditions = context.conditions ++ conditions ++ field.conditions.drop(inner))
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
        case ConfigNode.Tupled(left, right, true)       => sequential(left, go(right))
        case ConfigNode.Tupled(left, right, false)      => go(left) ++ go(right)
        case ConfigNode.Product(nodes, true)            =>
          nodes.foldRight(List.empty[ConfigKey])(sequential(_, _))
        case ConfigNode.Product(nodes, false)       => nodes.flatMap(go)
        case ConfigNode.Select(condition, whenLeft) => sequential(condition, go(whenLeft))
        case ConfigNode.Cases(condition, cases)     =>
          sequential(condition, cases.flatMap { case (_, node) => go(node) })
        case ConfigNode.Dynamic(node) => go(node)
      }

    def sequential(first: ConfigNode, next: => List[ConfigKey]): List[ConfigKey] = {
      val keys = go(first)
      if (keys.nonEmpty && !defaulted(first)) keys
      else keys ++ next
    }

    go(node).distinct
  }

  private def defaulted(node: ConfigNode): Boolean =
    node match {
      case ConfigNode.Key(_, _) | ConfigNode.Failed | ConfigNode.Unknown => false
      case ConfigNode.Constant(_) | ConfigNode.Default(_, _)             => true
      case ConfigNode.Optional(_)                                        => true
      case ConfigNode.As(_, node)                                        => defaulted(node)
      case ConfigNode.Secret(node)                                       => defaulted(node)
      case ConfigNode.Described(_, node)                                 => defaulted(node)
      case ConfigNode.Mapped(node)                                       => defaulted(node)
      case ConfigNode.IMap(_, node)                                      => defaulted(node)
      case ConfigNode.Or(nodes)                                          => nodes.exists(defaulted)
      case ConfigNode.Alt(nodes)                                         => nodes.exists(defaulted)
      case ConfigNode.Tupled(left, right, _) => defaulted(left) && defaulted(right)
      case ConfigNode.Product(nodes, _)      => nodes.forall(defaulted)
      case ConfigNode.Select(condition, _)   => defaulted(condition)
      case ConfigNode.Cases(condition, _)    => defaulted(condition)
      case ConfigNode.Dynamic(node)          => defaulted(node)
    }

  private def valueCondition(
    keys: List[ConfigKey],
    conjunction: String,
    values: List[String],
    orMissing: Boolean
  ): ConfigCondition =
    condition(keys, values, Nil) { format =>
      val described = (if (orMissing) List("missing") else Nil) ++ values.map(format.code)
      s"${subject(keys, format, conjunction)} is ${join(described, "or")}"
    }

  private def missingCondition(keys: List[ConfigKey]): ConfigCondition =
    condition(keys, Nil, List(keys))(missing(keys, _))

  private def anyMissingCondition(groups: List[List[ConfigKey]]): ConfigCondition = {
    val keys = groups.flatten.distinct
    condition(keys, Nil, groups) { format =>
      val description =
        if (groups.forall(_.lengthCompare(1) == 0)) s"${describe(keys, format, "or")} is missing"
        else joinClauses(groups.map(missing(_, format)), "or")
      if (groups.lengthCompare(1) > 0) s"either $description" else description
    }
  }

  private def partialCondition(keys: List[ConfigKey], rest: List[ConfigKey]): ConfigCondition = {
    val all = (keys ++ rest).distinct
    condition(all, Nil, keys.map(key => (key :: rest).distinct)) { format =>
      val described = describe(keys, format, "and")
      val some =
        if (keys.lengthCompare(2) == 0) s"exactly one of $described is missing"
        else s"some but not all of $described are missing"
      s"either ${joinClauses(List(some, missing(all, format)), "or")}"
    }
  }

  private def selectedCondition(keys: List[ConfigKey], conjunction: String): ConfigCondition =
    condition(keys, Nil, Nil) { format =>
      val value =
        if (keys.isEmpty) "the value"
        else s"the value of ${describe(keys, format, conjunction)}"
      s"$value requires it"
    }

  private def condition(
    keys: List[ConfigKey],
    values: List[String],
    missing: List[List[ConfigKey]]
  )(
    describe: Format => String
  ): ConfigCondition =
    ConfigConditionImpl(
      keys = keys,
      values = values,
      description = describe(plain),
      markdown = describe(markdown),
      missing = missing,
      qualified = false
    )

  private def missing(keys: List[ConfigKey], format: Format): String = {
    val verb = if (keys.lengthCompare(1) == 0) "is" else "are"
    s"${describe(keys, format, "and")} $verb missing"
  }

  private def set(keys: List[ConfigKey], format: Format): String = {
    val described = s"${describe(keys, format, "or")} is set"
    if (keys.lengthCompare(1) > 0) s"either $described" else described
  }

  private def subject(keys: List[ConfigKey], format: Format, conjunction: String): String =
    keys match {
      case Nil      => "the value"
      case _ :: Nil => describe(keys, format, conjunction)
      case keys     => s"the value of ${describe(keys, format, conjunction)}"
    }

  private def describe(keys: List[ConfigKey], format: Format, conjunction: String): String = {
    val groups = keyParts(keys, format, plural = conjunction == "and")
    if (conjunction != "and") join(groups.flatten, conjunction)
    else if (groups.lengthCompare(2) > 0) joinClauses(groups.map(join(_, "and")), "and")
    else join(groups.map(join(_, "and")), "and")
  }

  private def keyParts(
    keys: List[ConfigKey],
    format: Format,
    plural: Boolean
  ): List[List[String]] = {
    val all = keys.toVector

    def kind(index: Int): Option[(String, String)] =
      all.lift(index).collect {
        case ConfigKey.Named(prefix, _, suffix) if prefix.nonEmpty => (prefix, suffix)
      }

    all.indices.toList.foldRight(List.empty[List[String]]) { (index, groups) =>
      def same(other: Int): Boolean = kind(index).isDefined && kind(other) == kind(index)

      val part =
        all(index) match {
          case ConfigKey.Named(prefix, name, suffix) =>
            val shown = if (plural && same(index + 1)) pluralize(prefix) else prefix
            val before = if (prefix.isEmpty || same(index - 1)) "" else s"${format.text(shown)} "
            val after = if (suffix.isEmpty || same(index + 1)) "" else s" ${format.text(suffix)}"
            val part = before + format.code(name) + after
            if (before.isEmpty) part else uncapitalize(part)
          case key =>
            uncapitalize(format.text(key.description))
        }

      groups match {
        case group :: rest if same(index + 1) => (part :: group) :: rest
        case groups                           => List(part) :: groups
      }
    }
  }

  private val pluralIes: Pattern =
    Pattern.compile(".*[^aeiou]y", Pattern.CASE_INSENSITIVE)

  private val pluralEs: Pattern =
    Pattern.compile(".*(?:s|x|z|ch|sh)", Pattern.CASE_INSENSITIVE)

  private def pluralize(noun: String): String =
    if (pluralIes.matcher(noun).matches) s"${noun.dropRight(1)}ies"
    else if (pluralEs.matcher(noun).matches) s"${noun}es"
    else s"${noun}s"

  private def join(parts: List[String], conjunction: String): String =
    parts match {
      case init :+ last if init.nonEmpty => s"${init.mkString(", ")} $conjunction $last"
      case parts                         => parts.mkString
    }

  private def joinClauses(clauses: List[String], conjunction: String): String =
    clauses match {
      case init :+ last if init.nonEmpty => s"${init.mkString(", ")}, $conjunction $last"
      case clauses                       => clauses.mkString
    }

  private final case class Format(text: String => String, code: String => String)

  private val plain: Format =
    Format(identity, identity)

  private val markdown: Format =
    Format(escapeText, code)

  private def render(value: Any): String =
    value match {
      case Rendered(text) => text
      case value          => String.valueOf(value)
    }

  private def text(value: Any): Option[String] =
    value match {
      case Absent => None
      case value  => Some(render(value))
    }

  private def encoded(value: Any): Boolean =
    value match {
      case Rendered(_) | Absent => false
      case _                    => true
    }

  private def byConditions[A](items: List[A])(
    conditions: A => List[ConfigCondition]
  ): List[(List[ConfigCondition], List[A])] = {
    val groups =
      items.foldLeft(List.empty[(List[ConfigCondition], List[A])]) { case (groups, item) =>
        val key = mergeAdjacent(conditions(item))
        groups.indexWhere(_._1 == key) match {
          case -1    => groups :+ ((key, List(item)))
          case index => groups.updated(index, (key, groups(index)._2 :+ item))
        }
      }

    val (unconditional, conditional) = groups.partition(_._1.isEmpty)
    unconditional ++ conditional
  }

  def renderMarkdown(fields: List[ConfigField]): String = {
    val (sections, _) =
      byConditions(fields)(_.conditions).foldLeft((List.empty[String], Map.empty[String, Int])) {
        case ((sections, numbers), (conditions, fields)) =>
          val heading =
            if (conditions.isEmpty) Nil
            else List(s"When ${joinClauses(conditions.map(_.markdown), "and")}:")
          val (table, footnotes, numbered) = renderTable(fields, conditions, numbers)
          (sections ++ heading ++ (table :: footnotes), numbered)
      }

    sections.mkString("\n\n")
  }

  private def renderTable(
    fields: List[ConfigField],
    section: List[ConfigCondition],
    numbers: Map[String, Int]
  ): (String, List[String], Map[String, Int]) = {
    type Note = ((List[ConfigKey], List[ConfigCondition]), Option[String])

    def valued(default: ConfigDefault): Boolean =
      default.value.isDefined || default.redacted

    def shown(field: ConfigField): List[ConfigDefault] =
      field.defaults.filter(default => valued(default) && !default.combined)

    def split(field: ConfigField, default: ConfigDefault): Boolean =
      default.keys.toSet != field.keys.toSet || default.conditions.nonEmpty

    def usage(default: ConfigDefault): (List[ConfigKey], List[ConfigCondition]) =
      (default.keys, default.conditions)

    def described(default: ConfigDefault): Note =
      (usage(default), Some(if (default.redacted) "a redacted value" else code(default.value.get)))

    def note(field: ConfigField)(default: ConfigDefault): Note =
      if (!default.combined) (usage(default), None)
      else if (valued(default)) described(default)
      else
        fields
          .takeWhile(_ ne field)
          .flatMap(_.defaults)
          .filter(other => other.combined && valued(other) && usage(other) == usage(default))
          .lastOption
          .fold((usage(default), None): Note)(described)

    def implied(field: ConfigField)(condition: ConfigCondition): Boolean =
      holds(condition, missingWhen(field))

    def covers(field: ConfigField)(default: ConfigDefault): Boolean = {
      val conditions =
        if (default.conditions.isEmpty) List(missingCondition(default.keys))
        else default.conditions
      conditions.forall(implied(field)) && note(field)(default)._2.isEmpty
    }

    def conditionsOf(note: Note): List[ConfigCondition] =
      note match {
        case ((keys, Nil), _) => List(missingCondition(keys))
        case ((_, others), _) => others
      }

    def implies(first: Note, second: Note): Boolean =
      conditionsOf(second).forall(holds(_, clauses(conditionsOf(first))))

    def optionalWhen(field: ConfigField): List[Note] = {
      val notes = field.defaults.map(note(field)).distinct
      val shown = if (field.defaults.exists(covers(field))) notes.filter(_._2.isDefined) else notes

      def redundant(index: Int): Boolean = {
        val candidate = shown(index)
        candidate._2.isEmpty &&
        shown.indices.exists { other =>
          other != index && implies(candidate, shown(other)) &&
          (other < index || !implies(shown(other), candidate))
        }
      }

      shown.indices.filterNot(redundant).map(shown).toList
    }

    val splits =
      fields.flatMap { field =>
        shown(field).filter(split(field, _)).map(default => (usage(default), None): Note) ++
          optionalWhen(field)
      }.distinct

    def equivalent(first: List[ConfigCondition], second: List[ConfigCondition]): Boolean =
      first.forall(holds(_, clauses(second))) && second.forall(holds(_, clauses(first)))

    def overridden(split: Note): List[List[ConfigKey]] = {
      val ((keys, _), _) = split
      fields.flatMap { field =>
        optionalWhen(field).filter(_._2.isDefined).dropWhile(_ != split).drop(1).flatMap {
          case later @ ((laterKeys, _), _) =>
            val extra = laterKeys.filterNot(keys.contains)
            val narrowed = conditionsOf(split) :+ missingCondition(extra)
            if (extra.nonEmpty && equivalent(conditionsOf(later), narrowed)) List(extra) else Nil
        }
      }.distinct
    }

    def text(split: Note): String = {
      val own = conditionsOf(split)
      val fallbacks =
        section.filter(condition =>
          missingGroups(condition).nonEmpty && !holds(condition, clauses(own))
        )
      val exclusions = overridden(split).map(set(_, markdown))
      val when = joinClauses(conjunction(fallbacks ++ own).map(_.markdown) ++ exclusions, "and")
      split._2.fold(s"Only when $when.")(value => s"Defaults to $value when $when.")
    }

    val texts = splits.map(split => (split, text(split)))

    val numbered =
      texts.foldLeft(numbers) { case (numbers, (_, text)) =>
        if (numbers.contains(text)) numbers else numbers.updated(text, numbers.size + 1)
      }

    val footnotes = texts.map { case (split, text) => (split, numbered(text)) }.toMap

    val columns =
      List(
        "Key" -> fields.map(field => keysCell(field.keys)),
        "Description" -> fields.map(field => field.description.fold("")(singleLine)),
        "Type" -> fields.map(field => field.typeName.fold("")(typeCell)),
        "Default" -> fields.map { field =>
          val values =
            shown(field).map { default =>
              val note: Note = (usage(default), None)
              val footnote = if (split(field, default)) footnotes.get(note) else None
              val value = if (default.redacted) "Redacted" else default.value.fold("")(code)
              value + footnote.fold("")(superscript)
            }
          join(values, "or")
        },
        "Required" -> fields.map { field =>
          optionalWhen(field).flatMap(footnotes.get).distinct.sorted match {
            case _ if !field.optional => "Yes"
            case notes                => s"No${notes.map(superscript).mkString(",")}"
          }
        },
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
      texts.map(_._2).distinct.sortBy(numbered).map(text => s"${superscript(numbered(text))} $text")

    (table, notes, numbered)
  }

  private def keysCell(keys: List[ConfigKey]): String =
    keyParts(keys, markdown, plural = false).flatten match {
      case first :: rest => join(first.capitalize :: rest, "or")
      case Nil           => ""
    }

  private def singleLine(text: String): String =
    text.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')

  private def typeCell(typeName: String): String =
    join(typeName.split(" or ").toList.map(name => code(simpleName(name))), "or")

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

  def renderEnvFile(fields: List[ConfigField]): String =
    renderLines(fields, envFile).mkString("\n")

  def renderConfigMap(fields: List[ConfigField], name: String): String = {
    val data =
      renderLines(fields, configMap) match {
        case Nil   => List("data: {}")
        case lines => "data:" :: lines.map(line => if (line.isEmpty) line else s"  $line")
      }

    (List("apiVersion: v1", "kind: ConfigMap", "metadata:", s"  name: ${yamlName(name)}") ++ data)
      .mkString("\n")
  }

  def renderProperties(fields: List[ConfigField]): String =
    renderLines(fields, properties).mkString("\n")

  private final case class Syntax(
    name: ConfigKey => Option[String],
    writable: (String, String) => Boolean,
    line: (String, String) => String
  )

  private val envFile: Syntax =
    Syntax(
      name = ConfigKey.Env.unapply,
      writable = (name, value) => portableName(name) && envValue(value),
      line = (name, value) => s"$name=$value"
    )

  private val configMap: Syntax =
    Syntax(
      name = ConfigKey.Env.unapply,
      writable = (name, _) => portableName(name),
      line = (name, value) => s"${yamlName(name)}: ${yamlString(value)}"
    )

  private val properties: Syntax =
    Syntax(
      name = ConfigKey.Prop.unapply,
      writable = (_, _) => true,
      line = (name, value) =>
        s"${escapeProperty(name, key = true)}=${escapeProperty(value, key = false)}"
    )

  private def renderLines(fields: List[ConfigField], syntax: Syntax): List[String] = {
    val all = fields.toVector

    val names =
      all.map(_.keys.flatMap(key => syntax.name(key).map(name => (key, name))).headOption)

    val values =
      all.zip(names).map {
        case (field, Some((_, name))) if !field.combinedAlternative =>
          field.defaults.lastOption
            .filter(_.encoded)
            .flatMap(_.value)
            .filter(syntax.writable(name, _))
        case _ => None
      }

    val defaultKeys =
      all.map(_.defaults.flatMap(_.keys).distinct)

    def standalone(index: Int): Boolean =
      (names(index), values(index)) match {
        case (Some((key, _)), Some(_)) =>
          all.indices.forall(other => other == index || !all(other).keys.contains(key))
        case _ => false
      }

    def uncommented(index: Int): Boolean = {
      val shared = defaultKeys.filter(_.exists(all(index).keys.contains))
      standalone(index) && shared.forall { keys =>
        all.indices.filter(all(_).keys.exists(keys.contains)).forall(standalone)
      }
    }

    val entries =
      all.indices.toList.flatMap { index =>
        names(index).map { case (_, name) =>
          val line = syntax.line(name, values(index).getOrElse(""))
          (all(index), if (uncommented(index)) line else s"# $line")
        }
      }

    val sections =
      byConditions(entries)(_._1.conditions).flatMap { case (conditions, entries) =>
        val heading =
          if (conditions.isEmpty) Nil
          else comment(s"When ${joinClauses(conditions.map(_.description), "and")}:")

        paragraphs(entries) match {
          case first :: rest => (heading ++ first) :: rest
          case Nil           => Nil
        }
      }

    sections.flatMap("" :: _).drop(1)
  }

  private def paragraphs(entries: List[(ConfigField, String)]): List[List[String]] =
    entries match {
      case (field, line) :: rest =>
        field.description match {
          case Some(description) =>
            (comment(description) :+ line) :: paragraphs(rest)
          case None =>
            val (lines, next) = entries.span(_._1.description.isEmpty)
            lines.map(_._2) :: paragraphs(next)
        }
      case Nil => Nil
    }

  private val lineBreaks: Pattern =
    Pattern.compile("\\r\\n|[\\n\\r\\u0085\\u2028\\u2029]")

  private def comment(text: String): List[String] =
    lineBreaks.split(text).toList.map(line => if (line.isEmpty) "#" else s"# $line")

  private val portableNames: Pattern =
    Pattern.compile("[-._A-Za-z][-._A-Za-z0-9]*")

  private def portableName(name: String): Boolean =
    portableNames.matcher(name).matches

  private def envValue(value: String): Boolean = {
    def blank(char: Char): Boolean = char.isWhitespace || char.isSpaceChar
    value.isEmpty || (
      !value.exists(char => char.isControl || char == '#' || char == '$') &&
        !blank(value.head) && !blank(value.last) && !"\"'`".contains(value.head)
    )
  }

  private val yamlPlain: Pattern =
    Pattern.compile("[A-Za-z_][-._A-Za-z0-9]*")

  private val yamlReserved: Set[String] =
    Set("y", "yes", "n", "no", "true", "false", "on", "off", "null")

  private def yamlName(name: String): String =
    if (yamlPlain.matcher(name).matches && !yamlReserved.contains(name.toLowerCase)) name
    else yamlString(name)

  private def yamlString(text: String): String =
    text
      .map {
        case '\\'                      => "\\\\"
        case '"'                       => "\\\""
        case '\n'                      => "\\n"
        case '\r'                      => "\\r"
        case '\t'                      => "\\t"
        case char if yamlEscaped(char) => "\\u%04x".format(char.toInt)
        case char                      => char.toString
      }
      .mkString("\"", "", "\"")

  private def yamlEscaped(char: Char): Boolean =
    char.isControl || char == 0x2028 || char == 0x2029 || char == 0xfeff

  private def escapeProperty(text: String, key: Boolean): String =
    text.zipWithIndex.map {
      case ('\\', _)                                 => "\\\\"
      case (' ', index) if key || index == 0         => "\\ "
      case ('\t', _)                                 => "\\t"
      case ('\n', _)                                 => "\\n"
      case ('\r', _)                                 => "\\r"
      case ('\f', _)                                 => "\\f"
      case (char, _) if key && "=:#!".contains(char) => s"\\$char"
      case (char, _) if char < 0x20 || char > 0x7e   => "\\u%04X".format(char.toInt)
      case (char, _)                                 => char.toString
    }.mkString
}
