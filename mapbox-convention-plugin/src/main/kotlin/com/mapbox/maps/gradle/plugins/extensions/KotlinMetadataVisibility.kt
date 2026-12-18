package com.mapbox.maps.gradle.plugins.extensions

import javassist.CtBehavior
import javassist.CtClass
import javassist.CtField
import javassist.NotFoundException
import javassist.bytecode.AnnotationsAttribute
import javassist.bytecode.AttributeInfo
import javassist.bytecode.annotation.Annotation
import javassist.bytecode.annotation.ArrayMemberValue
import javassist.bytecode.annotation.IntegerMemberValue
import javassist.bytecode.annotation.StringMemberValue
import kotlinx.metadata.Flag
import kotlinx.metadata.Flags
import kotlinx.metadata.KmFunction
import kotlinx.metadata.KmProperty
import kotlinx.metadata.jvm.JvmFieldSignature
import kotlinx.metadata.jvm.JvmMethodSignature
import kotlinx.metadata.jvm.KotlinClassMetadata
import kotlinx.metadata.jvm.fieldSignature
import kotlinx.metadata.jvm.getterSignature
import kotlinx.metadata.jvm.setterSignature
import kotlinx.metadata.jvm.signature
import kotlinx.metadata.jvm.syntheticMethodForAnnotations
import org.gradle.api.logging.Logging
import java.util.concurrent.ConcurrentHashMap

private const val KOTLIN_METADATA_ANNOTATION = "kotlin.Metadata"
private const val PUBLISHED_API_ANNOTATION = "kotlin.PublishedApi"

private val logger = Logging.getLogger("KotlinMetadataVisibility")
private val unreadableMetadataVersions = ConcurrentHashMap.newKeySet<String>()

/**
 * Whether this class, or a class it is nested in, is Kotlin `internal`.
 */
internal fun CtClass.isInKotlinInternalScope(): Boolean {
  var ctClass: CtClass? = this
  while (ctClass != null) {
    if (ctClass.isKotlinInternal()) return true
    ctClass = try {
      ctClass.declaringClass
    } catch (e: NotFoundException) {
      null
    }
  }
  return false
}

/**
 * Whether this constructor or method is declared `internal` in Kotlin: a constructor, a function, or a
 * property accessor, in a class or in a file facade. Kotlin does not mangle the JVM names of these.
 */
internal fun CtBehavior.isKotlinInternalMember(): Boolean {
  if (attributes().hasAnnotation(PUBLISHED_API_ANNOTATION)) return false
  val jvmSignature = JvmMethodSignature(methodInfo2.name, methodInfo2.descriptor)
  val members = declaringClass.kotlinMembers() ?: return false
  members.constructors.firstOrNull { it.first == jvmSignature }?.let { return Flag.IS_INTERNAL(it.second) }
  members.functions.firstOrNull { it.signature == jvmSignature }?.let { return Flag.IS_INTERNAL(it.flags) }
  members.properties.firstOrNull { it.getterSignature == jvmSignature }
    ?.let { return Flag.IS_INTERNAL(it.getterFlags) && !declaringClass.isPublishedApi(it) }
  members.properties.firstOrNull { it.setterSignature == jvmSignature }
    ?.let { return Flag.IS_INTERNAL(it.setterFlags) && !declaringClass.isPublishedApi(it) }
  return false
}

/**
 * Whether this field belongs to a Kotlin `internal` property, such as an internal `const val` or `@JvmField`.
 */
internal fun CtField.isKotlinInternalMember(): Boolean {
  if (fieldInfo2.attributes.hasAnnotation(PUBLISHED_API_ANNOTATION)) return false
  val jvmSignature = JvmFieldSignature(fieldInfo2.name, fieldInfo2.descriptor)
  val members = declaringClass.kotlinMembers() ?: return false
  return members.properties.firstOrNull { it.fieldSignature == jvmSignature }
    ?.let { Flag.IS_INTERNAL(it.flags) && !declaringClass.isPublishedApi(it) } == true
}

/**
 * Kotlin puts a property's annotations, `@PublishedApi` included, on a synthetic `get<Name>$annotations` method,
 * not on its getter, setter or field.
 */
private fun CtClass.isPublishedApi(property: KmProperty): Boolean {
  val annotationsMethod = property.syntheticMethodForAnnotations ?: return false
  return declaredMethods.any {
    it.name == annotationsMethod.name &&
      it.methodInfo2.descriptor == annotationsMethod.desc &&
      it.attributes().hasAnnotation(PUBLISHED_API_ANNOTATION)
  }
}

private class KotlinMembers(
  val constructors: List<Pair<JvmMethodSignature?, Flags>>,
  val functions: List<KmFunction>,
  val properties: List<KmProperty>,
)

private fun CtClass.kotlinMembers(): KotlinMembers? {
  return when (val metadata = readKotlinMetadata()) {
    is KotlinClassMetadata.Class -> metadata.toKmClass().let { kmClass ->
      KotlinMembers(kmClass.constructors.map { it.signature to it.flags }, kmClass.functions, kmClass.properties)
    }
    is KotlinClassMetadata.FileFacade -> metadata.toKmPackage().let {
      KotlinMembers(emptyList(), it.functions, it.properties)
    }
    is KotlinClassMetadata.MultiFileClassPart -> metadata.toKmPackage().let {
      KotlinMembers(emptyList(), it.functions, it.properties)
    }
    else -> null
  }
}

/**
 * Whether the class's `@kotlin.Metadata` marks it `internal`; `@PublishedApi` classes count as public.
 */
private fun CtClass.isKotlinInternal(): Boolean {
  if (classFile2.attributes.hasAnnotation(PUBLISHED_API_ANNOTATION)) return false
  val classMetadata = readKotlinMetadata() as? KotlinClassMetadata.Class ?: return false
  return Flag.IS_INTERNAL(classMetadata.toKmClass().flags)
}

private fun CtClass.readKotlinMetadata(): KotlinClassMetadata? {
  val metadata = classFile2.attributes.findAnnotation(KOTLIN_METADATA_ANNOTATION) ?: return null
  val header = kotlinx.metadata.jvm.Metadata(
    kind = metadata.intValue("k"),
    metadataVersion = metadata.intArrayValue("mv"),
    data1 = metadata.stringArrayValue("d1"),
    data2 = metadata.stringArrayValue("d2"),
    extraString = metadata.stringValue("xs"),
    packageName = metadata.stringValue("pn"),
    extraInt = metadata.intValue("xi"),
  )
  return KotlinClassMetadata.read(header).also {
    val version = header.metadataVersion.joinToString(".")
    if (it == null && unreadableMetadataVersions.add(version)) {
      logger.warn(
        "japicmp: kotlinx-metadata-jvm cannot read Kotlin metadata version $version (e.g. in $name), " +
          "so Kotlin internal declarations are reported. Bump kotlinxMetadata in libs.versions.toml."
      )
    }
  }
}

private fun CtBehavior.attributes(): List<AttributeInfo> = methodInfo2.attributes

private fun List<*>.hasAnnotation(name: String): Boolean = findAnnotation(name) != null

private fun List<*>.findAnnotation(name: String): Annotation? {
  return filterIsInstance<AnnotationsAttribute>()
    .filter { it.name == AnnotationsAttribute.visibleTag || it.name == AnnotationsAttribute.invisibleTag }
    .firstNotNullOfOrNull { it.getAnnotation(name) }
}

private fun Annotation.intValue(name: String): Int? =
  (getMemberValue(name) as? IntegerMemberValue)?.value

private fun Annotation.stringValue(name: String): String? =
  (getMemberValue(name) as? StringMemberValue)?.value

private fun Annotation.intArrayValue(name: String): IntArray? =
  (getMemberValue(name) as? ArrayMemberValue)?.value
    ?.map { (it as IntegerMemberValue).value }?.toIntArray()

private fun Annotation.stringArrayValue(name: String): Array<String>? =
  (getMemberValue(name) as? ArrayMemberValue)?.value
    ?.map { (it as StringMemberValue).value }?.toTypedArray()
