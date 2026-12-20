/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

/**
  * Condition for when fields of a configuration are used.
  */
sealed abstract class ConfigCondition {

  /**
    * Returns the keys of the value which the condition depends on.
    */
  def keys: List[ConfigKey]

  /**
    * Returns the values for which the condition holds, if known.
    */
  def values: List[String]

  /**
    * Returns a description of the condition.
    */
  def description: String

  /**
    * Returns a description of the condition as markdown,
    * with names and values as code spans.
    */
  def markdown: String
}

private[ciris] object ConfigCondition {

  /**
    * Condition which holds when all keys of any
    * of the `missing` groups are missing.
    *
    * Qualified conditions are not merged
    * with other conditions.
    */
  final case class ConfigConditionImpl(
    keys: List[ConfigKey],
    values: List[String],
    description: String,
    markdown: String,
    missing: List[List[ConfigKey]],
    qualified: Boolean
  ) extends ConfigCondition {
    override final def toString: String =
      s"ConfigCondition($description)"
  }
}
