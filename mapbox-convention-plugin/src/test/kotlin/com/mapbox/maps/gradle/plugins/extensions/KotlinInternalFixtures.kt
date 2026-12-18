package com.mapbox.maps.gradle.plugins.extensions

internal class InternalClass {
  public class Nested
}

internal interface InternalInterface

internal object InternalObject

public class PublicClass {
  public class Nested
}

@PublishedApi
internal class PublishedApiClass

public class Members internal constructor(public val value: Int) {
  public constructor() : this(0)

  internal val internalProperty: Int = 0

  public var internalSetter: Int = 0
    internal set

  @PublishedApi
  internal val publishedApiProperty: Int = 0

  internal fun internalFunction(): Unit = Unit

  public fun publicFunction(): Unit = Unit

  @PublishedApi
  internal fun publishedApiFunction(): Unit = Unit

  @JvmField
  internal val internalJvmField: Int = 0

  @JvmField
  @PublishedApi
  internal val publishedApiJvmField: Int = 0
}

internal const val INTERNAL_CONST: Int = 0

internal fun internalTopLevelFunction(): Unit = Unit

public fun publicTopLevelFunction(): Unit = Unit

@PublishedApi
internal val publishedApiTopLevelProperty: Int = 0
