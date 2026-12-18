package com.mapbox.maps.gradle.plugins.extensions

import javassist.ClassPool
import javassist.CtClass
import javassist.CtMethod
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

public class KotlinMetadataVisibilityTest {

  @Test
  public fun internalTypesAreInInternalScope() {
    assertTrue(ctClass<InternalClass>().isInKotlinInternalScope())
    assertTrue(ctClass<InternalInterface>().isInKotlinInternalScope())
    assertTrue(ctClass<InternalObject>().isInKotlinInternalScope())
  }

  @Test
  public fun classNestedInInternalClassIsInInternalScope() {
    assertTrue(ctClass<InternalClass.Nested>().isInKotlinInternalScope())
  }

  @Test
  public fun publicAndPublishedApiTypesAreNotInInternalScope() {
    assertFalse(ctClass<PublicClass>().isInKotlinInternalScope())
    assertFalse(ctClass<PublicClass.Nested>().isInKotlinInternalScope())
    assertFalse(ctClass<PublishedApiClass>().isInKotlinInternalScope())
    assertFalse(ctClass<String>().isInKotlinInternalScope())
  }

  @Test
  public fun constructors() {
    val members = ctClass<Members>()
    assertTrue(members.getDeclaredConstructor(arrayOf(CtClass.intType)).isKotlinInternalMember())
    assertFalse(members.getDeclaredConstructor(emptyArray()).isKotlinInternalMember())
  }

  @Test
  public fun functions() {
    val members = ctClass<Members>()
    assertTrue(members.mangledMethod("internalFunction").isKotlinInternalMember())
    assertFalse(members.getDeclaredMethod("publicFunction").isKotlinInternalMember())
    assertFalse(members.getDeclaredMethod("publishedApiFunction").isKotlinInternalMember())
  }

  @Test
  public fun propertyAccessors() {
    val members = ctClass<Members>()
    assertTrue(members.mangledMethod("getInternalProperty").isKotlinInternalMember())
    assertFalse(members.getDeclaredMethod("getInternalSetter").isKotlinInternalMember())
    assertTrue(members.mangledMethod("setInternalSetter").isKotlinInternalMember())
    assertFalse(members.getDeclaredMethod("getValue").isKotlinInternalMember())
  }

  @Test
  public fun publishedApiPropertyIsNotInternal() {
    assertFalse(ctClass<Members>().getDeclaredMethod("getPublishedApiProperty").isKotlinInternalMember())
    assertFalse(fileFacade().getDeclaredMethod("getPublishedApiTopLevelProperty").isKotlinInternalMember())
  }

  @Test
  public fun fields() {
    val members = ctClass<Members>()
    assertTrue(members.getDeclaredField("internalJvmField").isKotlinInternalMember())
    assertFalse(members.getDeclaredField("publishedApiJvmField").isKotlinInternalMember())
    assertTrue(fileFacade().getDeclaredField("INTERNAL_CONST").isKotlinInternalMember())
  }

  @Test
  public fun topLevelFunctions() {
    assertTrue(fileFacade().getDeclaredMethod("internalTopLevelFunction").isKotlinInternalMember())
    assertFalse(fileFacade().getDeclaredMethod("publicTopLevelFunction").isKotlinInternalMember())
  }

  /** Kotlin appends `$<module>` to the JVM names of internal members of classes. */
  private fun CtClass.mangledMethod(name: String): CtMethod =
    declaredMethods.single { it.name.startsWith("$name$") }

  private fun fileFacade(): CtClass =
    ClassPool.getDefault().get("com.mapbox.maps.gradle.plugins.extensions.KotlinInternalFixturesKt")

  private inline fun <reified T> ctClass(): CtClass =
    ClassPool.getDefault().get(T::class.java.name)
}
