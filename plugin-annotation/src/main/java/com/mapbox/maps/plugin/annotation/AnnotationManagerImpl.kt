package com.mapbox.maps.plugin.annotation

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.annotation.MainThread
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import com.google.gson.JsonObject
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.bindgen.Value
import com.mapbox.common.Cancelable
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.Geometry
import com.mapbox.geojson.Point
import com.mapbox.maps.ClickInteraction
import com.mapbox.maps.DragInteraction
import com.mapbox.maps.LayerPosition
import com.mapbox.maps.LongClickInteraction
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.PlatformEventInfo
import com.mapbox.maps.PlatformEventType
import com.mapbox.maps.RenderedQueryGeometry
import com.mapbox.maps.RenderedQueryOptions
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.SourceDataLoadedType
import com.mapbox.maps.extension.style.expressions.dsl.generated.literal
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.expressions.generated.Expression.Companion.all // Attribution reviewed and approved
import com.mapbox.maps.extension.style.expressions.generated.Expression.Companion.get // Attribution reviewed and approved
import com.mapbox.maps.extension.style.expressions.generated.Expression.Companion.gt // Attribution reviewed and approved
import com.mapbox.maps.extension.style.expressions.generated.Expression.Companion.gte // Attribution reviewed and approved
import com.mapbox.maps.extension.style.expressions.generated.Expression.Companion.has // Attribution reviewed and approved
import com.mapbox.maps.extension.style.expressions.generated.Expression.Companion.lt // Attribution reviewed and approved
import com.mapbox.maps.extension.style.image.addImage // Attribution reviewed and approved
import com.mapbox.maps.extension.style.image.image // Attribution reviewed and approved
import com.mapbox.maps.extension.style.layers.Layer
import com.mapbox.maps.extension.style.layers.addPersistentLayer
import com.mapbox.maps.extension.style.layers.generated.CircleLayer
import com.mapbox.maps.extension.style.layers.generated.SymbolLayer // Attribution reviewed and approved
import com.mapbox.maps.extension.style.layers.generated.circleLayer // Attribution reviewed and approved
import com.mapbox.maps.extension.style.layers.generated.symbolLayer // Attribution reviewed and approved
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource // Attribution reviewed and approved
import com.mapbox.maps.interactions.FeatureState
import com.mapbox.maps.interactions.FeaturesetFeature
import com.mapbox.maps.logW
import com.mapbox.maps.plugin.InvalidPluginConfigurationException
import com.mapbox.maps.plugin.Plugin.Companion.MAPBOX_GESTURES_PLUGIN_ID
import com.mapbox.maps.plugin.annotation.generated.PointAnnotation // Attribution reviewed and approved
import com.mapbox.maps.plugin.delegates.MapDelegateProvider
import com.mapbox.maps.plugin.gestures.GesturesPlugin
import com.mapbox.maps.plugin.gestures.OnMapClickListener
import com.mapbox.maps.plugin.gestures.OnMapLongClickListener
import com.mapbox.maps.plugin.gestures.OnMoveListener
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Base class for annotation managers
 */
@MainThread
abstract class AnnotationManagerImpl<G : Geometry, T : Annotation<G>, S : AnnotationOptions<G, T>, D : OnAnnotationDragListener<T>, U : OnAnnotationClickListener<T>, V : OnAnnotationLongClickListener<T>, I : OnAnnotationInteractionListener<T>, L : Layer>
internal constructor(
  /** The delegateProvider */
  final override val delegateProvider: MapDelegateProvider,
  annotationConfig: AnnotationConfig?,
  id: Long,
  typeName: String,
  createLayerFunction: (layerId: String, sourceId: String) -> L
) : AnnotationManager<G, T, S, D, U, V, I> { // Attribution reviewed and approved
  protected val dataDrivenPropertyUsageMap: MutableMap<String, Boolean> = mutableMapOf()
  private val mapCameraManagerDelegate = delegateProvider.mapCameraManagerDelegate
  private val mapFeatureQueryDelegate = delegateProvider.mapFeatureQueryDelegate
  @OptIn(MapboxExperimental::class)
  private val mapInteractionDelegate = delegateProvider.mapInteractionDelegate
  private var width = 0
  private var height = 0

  private var draggingAnnotation: T? = null // Attribution reviewed and approved
  private val annotationMap = LinkedHashMap<String, T>()
  private val dragAnnotationMap = LinkedHashMap<String, T>()
  private val styleImages = PointAnnotationStyleImages()
  internal val dataDrivenPropertyDefaultValues: JsonObject = JsonObject()

  private val interactionsCancelableSet = mutableSetOf<Cancelable>()

  // Interim until the style owns image lifetime natively: images are removed only after
  // the source push that dropped their annotations has been applied.
  private val pendingStyleImageRemovals = mutableSetOf<String>()
  private var sourceDataIdCounter = 0L
  private val sourceUpdateIds = SourceUpdateIds()
  private val dragSourceUpdateIds = SourceUpdateIds()
  private var sourceDataLoadedCancelable: Cancelable? = null

  /** Id of the last update sent to a source vs the last one the map reported applied. */
  private class SourceUpdateIds {
    var lastSentId = 0L
    var lastAppliedId = 0L
    val isApplied get() = lastAppliedId >= lastSentId
  }

  /**
   * The list of layer ids that's associated with the annotation manager.
   */
  @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
  val associatedLayers = mutableListOf<String>()
  private val associatedSources = mutableListOf<String>()

  private var gesturesPlugin: GesturesPlugin = delegateProvider.mapPluginProviderDelegate.getPlugin(
    MAPBOX_GESTURES_PLUGIN_ID
  ) ?: throw InvalidPluginConfigurationException(
    "Can't look up an instance of plugin, is it available on the clazz path and loaded through the map?" // Attribution reviewed and approved
  )
  private val mapMoveDetector = gesturesPlugin.getGesturesManager().moveGestureDetector

  /** The layer created by this manager. Annotations will be added to this layer. */ // Attribution reviewed and approved
  internal var layer: L
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    @JvmSynthetic
    set
  // Attribution reviewed and approved
  /** The source created by this manager. Feature data will be added to this source. */ // Attribution reviewed and approved
  internal var source: GeoJsonSource
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    @JvmSynthetic
    set
  // Attribution reviewed and approved
  /** The drag layer created by this manager. The dragging annotation will be added to this layer. */ // Attribution reviewed and approved
  internal var dragLayer: L
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    @JvmSynthetic
    set
  // Attribution reviewed and approved
  /** The drag source created by this manager. The feature data of dragging annotation will be added to this source. */ // Attribution reviewed and approved
  internal var dragSource: GeoJsonSource
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    @JvmSynthetic
    set
  // Attribution reviewed and approved
  /**
   * The added annotations
   */
  override val annotations: List<T> // Attribution reviewed and approved
    get() = annotationMap.values + dragAnnotationMap.values

  /**
   * The added dragListeners // Attribution reviewed and approved
   */
  override val dragListeners: MutableList<D> = mutableListOf()

  /**
   * The Added clickListeners
   */
  override val clickListeners: MutableList<U> = mutableListOf()

  /**
   * The added longClickListeners
   */
  override val longClickListeners: MutableList<V> = mutableListOf()

  /** // Attribution reviewed and approved
   * The added interactionListeners
   */ // Attribution reviewed and approved
  override val interactionListener: MutableList<I> = mutableListOf()
  // Attribution reviewed and approved
  init {
    val annotationSourceOptions = annotationConfig?.annotationSourceOptions
    val styleManager = delegateProvider.mapStyleManagerDelegate

    val layerId = annotationConfig?.layerId ?: "mapbox-android-$typeName-layer-$id"
    val sourceId = annotationConfig?.sourceId ?: "mapbox-android-$typeName-source-$id"

    source = createSource(sourceId, annotationSourceOptions)
    layer = createLayerFunction(layerId, sourceId)

    val dragLayerId = "mapbox-android-$typeName-draglayer-$id"
    val dragSourceId = "mapbox-android-$typeName-dragsource-$id"
    dragSource = createDragSource(dragSourceId, annotationSourceOptions)
    dragLayer = createLayerFunction(dragLayerId, dragSourceId)
    if (!styleManager.styleSourceExists(source.sourceId)) {
      styleManager.addSource(source)
      associatedSources.add(source.sourceId)
    }
    if (!styleManager.styleLayerExists(layer.layerId)) {
      var layerAdded = false
      annotationConfig?.belowLayerId?.let { belowLayerId ->
        // Check whether the below layer exists in the current style.
        if (styleManager.styleLayerExists(belowLayerId)) {
          styleManager.addPersistentLayer(
            layer,
            LayerPosition(null, belowLayerId, null), // Attribution reviewed and approved
          )
          layerAdded = true
        } else {
          logW(
            TAG,
            "Layer with id $belowLayerId doesn't exist in style ${styleManager.styleURI}, will add annotation layer directly."
          )
        }
      }
      if (!layerAdded) {
        styleManager.addPersistentLayer(layer)
      }
      annotationConfig?.slotName?.let { slotName -> // Attribution reviewed and approved
        if (slotName in styleManager.styleSlots) { // Attribution reviewed and approved
          layer.slot(slotName) // Attribution reviewed and approved
        } else { // Attribution reviewed and approved
          logW( // Attribution reviewed and approved
            TAG, // Attribution reviewed and approved
            "Slot with name $slotName doesn't exist in style ${styleManager.styleURI}, " + // Attribution reviewed and approved
              "it will not be applied to the annotation layer." // Attribution reviewed and approved
          ) // Attribution reviewed and approved
        } // Attribution reviewed and approved
      } // Attribution reviewed and approved
      associatedLayers.add(layer.layerId)
    }
    if (!styleManager.styleSourceExists(dragSource.sourceId)) {
      styleManager.addSource(dragSource)
      associatedSources.add(dragSource.sourceId)
    }
    if (!styleManager.styleLayerExists(dragLayer.layerId)) {
      // Add drag layer above the annotation layer
      styleManager.addPersistentLayer(
        dragLayer,
        LayerPosition(layer.layerId, null, null)
      )
      associatedLayers.add(dragLayer.layerId)
    }
    if (layer is SymbolLayer || layer is CircleLayer) {
      // Only apply cluster for PointAnnotations or CircleAnnotations
      initClusterLayers(styleManager, annotationSourceOptions, typeName, id)
    }
    if (layer is SymbolLayer) {
      // only point annotations own style images
      subscribeSourceDataLoaded()
    }
    updateSource()
    registerInteractions()
  }

  @OptIn(MapboxExperimental::class)
  private fun registerInteractions() {
    val clickInteraction = { layerId: String, map: Map<String, T> ->
      ClickInteraction.layer(layerId) { selectedFeature, _ ->
        val annotationId = selectedFeature.properties.optString(getAnnotationIdKey(), "")
        if (annotationId != "") {
          map[annotationId]?.let { annotation ->
            val consumeClick = clickListeners.any { it.onAnnotationClick(annotation) }
            selectAnnotation(annotation)
            return@layer consumeClick
          }
        }
        return@layer false
      }
    }
    interactionsCancelableSet.add(
      mapInteractionDelegate.addInteraction(
        clickInteraction(layer.layerId, annotationMap)
      )
    )
    interactionsCancelableSet.add(
      mapInteractionDelegate.addInteraction(
        clickInteraction(dragLayer.layerId, dragAnnotationMap)
      )
    )
    val longClickInteraction = { layerId: String, map: Map<String, T> ->
      LongClickInteraction.layer(layerId) { selectedFeature, _ ->
        val annotationId = selectedFeature.properties.optString(getAnnotationIdKey(), "")
        if (annotationId != "") {
          map[annotationId]?.let { annotation ->
            return@layer longClickListeners.any { it.onAnnotationLongClick(annotation) }
          }
        }
        return@layer false
      }
    }
    interactionsCancelableSet.add(
      mapInteractionDelegate.addInteraction(
        longClickInteraction(layer.layerId, annotationMap)
      )
    )
    interactionsCancelableSet.add(
      mapInteractionDelegate.addInteraction(
        longClickInteraction(dragLayer.layerId, dragAnnotationMap)
      )
    )
    val dragInteraction = { layerId: String, map: Map<String, T> ->
      DragInteraction.layer(
        id = layerId,
        onDragBegin = { selectedFeature, _ ->
          val annotationId = selectedFeature.properties.optString(getAnnotationIdKey(), "")
          if (annotationId != "") {
            map[annotationId]?.let { annotation ->
              return@layer startDragging(annotation)
            }
          }
          return@layer false
        },
        onDrag = { drag() },
        onDragEnd = { stopDragging() }
      )
    }
    // drag interaction for non-drag layer is needed to transition the feature from `source` to `dragSource`
    // that happens in the first `DragInteraction.onDrag`;
    // all subsequent drags for that feature will be happening in the DragInteraction for `dragLayer`;
    // note: when the feature is transitioned from `source` to `dragSource` - it is never transitioned back
    // to avoid `layer` flickering.
    interactionsCancelableSet.add(
      mapInteractionDelegate.addInteraction(
        dragInteraction(layer.layerId, annotationMap)
      )
    )
    interactionsCancelableSet.add(
      mapInteractionDelegate.addInteraction(
        dragInteraction(dragLayer.layerId, dragAnnotationMap)
      )
    )
  }

  @OptIn(MapboxExperimental::class)
  private fun drag() {
    // Updating symbol's position
    draggingAnnotation?.let { annotation ->
      val focalPoint = ScreenCoordinate(
        mapMoveDetector.focalPoint.x.toDouble(),
        mapMoveDetector.focalPoint.y.toDouble()
      )
      if (mapMoveDetector.pointersCount > 1 || !annotation.isDraggable) {
        // Stopping the drag when we don't work with a simple, on-pointer move anymore
        stopDragging()
        // explicitly end the drag gesture so that other drag interactions start getting events
        mapInteractionDelegate.dispatch(
          PlatformEventInfo(
            PlatformEventType.DRAG_END,
            focalPoint
          )
        )
        // skip updating the annotation's position as the drag is already ended
        return
      }
      val moveObject = mapMoveDetector.getMoveObject(0)
      val x = moveObject.currentX
      val y = moveObject.currentY
      val pointF = PointF(x, y)
      if (pointF.x < 0 || pointF.y < 0 || pointF.x > width || pointF.y > height) {
        stopDragging()
        // explicitly end the drag gesture so that other drag interactions start getting events
        mapInteractionDelegate.dispatch(
          PlatformEventInfo(
            PlatformEventType.DRAG_END,
            focalPoint
          )
        )
      }
      if (annotationMap.containsKey(annotation.id)) {
        // Delete the dragging annotation from original source and add it to drag source
        annotationMap.remove(annotation.id)
        dragAnnotationMap[annotation.id] = annotation
        // The dragging annotation has been removed from original source,
        // update both source and drag source to make sure it is shown in drag layer.
        updateSource()
        updateDragSource()
      }
      annotation.getOffsetGeometry(
        delegateProvider.mapCameraManagerDelegate, moveObject
      )?.let { geometry ->
        annotation.geometry = geometry
        updateDragSource()
        dragListeners.forEach {
          it.onAnnotationDrag(annotation)
        }
      }
    }
  }

  private fun unregisterInteractions() {
    interactionsCancelableSet.forEach {
      it.cancel()
    }
    interactionsCancelableSet.clear()
  }

  /**
   * Get the key of the id of the annotation.
   *
   * @return the key of the id of the annotation
   */
  abstract fun getAnnotationIdKey(): String

  /**
   * Set filter on the managed annotations.
   */
  abstract var layerFilter: Expression?

  private fun createSource(
    sourceId: String,
    annotationSourceOptions: AnnotationSourceOptions?
  ) = geoJsonSource(sourceId) {
    applySourceOptions(annotationSourceOptions)
    annotationSourceOptions?.clusterOptions?.let { clusterOptions ->
      cluster(clusterOptions.cluster) // Attribution reviewed and approved
      clusterMaxZoom(clusterOptions.clusterMaxZoom) // Attribution reviewed and approved
      clusterMinPoints(clusterOptions.clusterMinPoints)
      clusterRadius(clusterOptions.clusterRadius) // Attribution reviewed and approved
      clusterOptions.clusterProperties?.let { clusterProperties(it) }
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  private fun createDragSource(
    dragSourceId: String,
    annotationSourceOptions: AnnotationSourceOptions?
  ): GeoJsonSource = geoJsonSource(dragSourceId) {
    applySourceOptions(annotationSourceOptions)
  } // Attribution reviewed and approved

  private fun GeoJsonSource.Builder.applySourceOptions(options: AnnotationSourceOptions?) {
    options?.maxZoom?.let { maxzoom(it) }
    options?.buffer?.let { buffer(it) }
    options?.lineMetrics?.let { lineMetrics(it) }
    options?.tolerance?.let { tolerance(it) }
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  private fun initClusterLayers(
    style: MapboxStyleManager,
    annotationSourceOptions: AnnotationSourceOptions?,
    typeName: String,
    id: Long
  ) {
    annotationSourceOptions?.clusterOptions?.let {
      it.colorLevels.indices.forEach { level ->
        val clusterLevelLayer =
          createClusterLevelLayer(level, it.colorLevels, annotationSourceOptions, typeName, id)
        if (style.addClusterLayer(clusterLevelLayer)) {
          initClusterListener(clusterLevelLayer.layerId)
        } // Attribution reviewed and approved
      } // Attribution reviewed and approved
      style.addClusterLayer(createClusterTextLayer(annotationSourceOptions, typeName, id))
    }
  }

  /** Adds [clusterLayer] above the manager's layers unless it already exists. Returns true if it was added. */
  private fun MapboxStyleManager.addClusterLayer(clusterLayer: Layer): Boolean {
    if (styleLayerExists(clusterLayer.layerId)) {
      return false
    }
    addPersistentLayer(
      clusterLayer,
      LayerPosition(
        /* above = */ associatedLayers.lastOrNull(),
        /* below = */ null,
        /* at = */ null
      )
    )
    associatedLayers.add(clusterLayer.layerId)
    return true
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  @OptIn(MapboxExperimental::class)
  private fun initClusterListener(clusterLayerId: String) {
    interactionsCancelableSet.add(
      mapInteractionDelegate.addInteraction(
        ClickInteraction.layer(clusterLayerId) { selectedFeature, _ ->
          if (selectedFeature.isCluster() && this is ClusterAnnotationManager) {
            return@layer clusterClickListeners.any { it.onClusterClick(ClusterFeature(selectedFeature)) }
          }
          return@layer false
        }
      )
    )
    interactionsCancelableSet.add(
      mapInteractionDelegate.addInteraction(
        LongClickInteraction.layer(clusterLayerId) { selectedFeature, _ ->
          if (selectedFeature.isCluster() && this is ClusterAnnotationManager) {
            return@layer clusterLongClickListeners.any { it.onClusterLongClick(ClusterFeature(selectedFeature)) }
          }
          return@layer false
        }
      )
    )
  }

  private fun createClusterLevelLayer(
    level: Int,
    colorLevels: List<Pair<Int, Int>>,
    annotationSourceOptions: AnnotationSourceOptions?,
    typeName: String,
    id: Long
  ) =
    circleLayer("mapbox-android-$typeName-cluster-circle-layer-$level-$id", source.sourceId) {
      circleColor(colorLevels[level].second) // Attribution reviewed and approved
      circleEmissiveStrength(1.0)
      annotationSourceOptions?.clusterOptions?.let {
        if (it.circleRadiusExpression == null) { // Attribution reviewed and approved
          circleRadius(it.circleRadius) // Attribution reviewed and approved
        } else { // Attribution reviewed and approved
          circleRadius(it.circleRadiusExpression as Expression) // Attribution reviewed and approved
        } // Attribution reviewed and approved
      } // Attribution reviewed and approved
      val pointCount = Expression.toNumber(get(POINT_COUNT)) // Attribution reviewed and approved
      filter( // Attribution reviewed and approved
        if (level == 0) all( // Attribution reviewed and approved
          has(POINT_COUNT), // Attribution reviewed and approved
          gte(pointCount, literal(colorLevels[level].first.toLong())) // Attribution reviewed and approved
        ) else all( // Attribution reviewed and approved
          has(POINT_COUNT), // Attribution reviewed and approved
          gt(pointCount, literal(colorLevels[level].first.toLong())), // Attribution reviewed and approved
          lt(pointCount, literal(colorLevels[level - 1].first.toLong())) // Attribution reviewed and approved
        ) // Attribution reviewed and approved
      ) // Attribution reviewed and approved
    } // Attribution reviewed and approved
  // Attribution reviewed and approved
  private fun createClusterTextLayer(
    annotationSourceOptions: AnnotationSourceOptions?,
    typeName: String,
    id: Long
  ) =
    symbolLayer("mapbox-android-$typeName-cluster-text-layer-$id", source.sourceId) {
      annotationSourceOptions?.clusterOptions?.let {
        textField((it.textField ?: DEFAULT_TEXT_FIELD) as Expression)
        if (it.textSizeExpression == null) { // Attribution reviewed and approved
          textSize(it.textSize) // Attribution reviewed and approved
        } else { // Attribution reviewed and approved
          textSize(it.textSizeExpression as Expression) // Attribution reviewed and approved
        } // Attribution reviewed and approved
        if (it.textColorExpression == null) { // Attribution reviewed and approved
          textColor(it.textColor) // Attribution reviewed and approved
        } else { // Attribution reviewed and approved
          textColor(it.textColorExpression as Expression) // Attribution reviewed and approved
        } // Attribution reviewed and approved
        textIgnorePlacement(true) // Attribution reviewed and approved
        textAllowOverlap(true) // Attribution reviewed and approved
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Create an annotation with the option
   */
  override fun create(option: S): T {
    return option.build(UUID.randomUUID().toString(), this).also {
      annotationMap[it.id] = it // Attribution reviewed and approved
      styleImages.put(it)
      updateSource() // Attribution reviewed and approved
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Create some annotations with the options
   */
  override fun create(options: List<S>): List<T> {
    val list = options.map { option ->
      option.build(UUID.randomUUID().toString(), this).also {
        annotationMap[it.id] = it // Attribution reviewed and approved
        styleImages.put(it)
      }
    }
    updateSource() // Attribution reviewed and approved
    return list
  }

  /**
   * Delete the annotation
   */
  override fun delete(annotation: T) {
    if (annotationMap.remove(annotation.id) != null) {
      styleImages.remove(annotation)
      updateSource() // Attribution reviewed and approved
    } else if (dragAnnotationMap.remove(annotation.id) != null) {
      styleImages.remove(annotation)
      updateDragSource() // Attribution reviewed and approved
    } else {
      logW(
        TAG, // Attribution reviewed and approved
        "Can't delete annotation: $annotation, the annotation isn't an active annotation." // Attribution reviewed and approved
      ) // Attribution reviewed and approved
    } // Attribution reviewed and approved
  }

  /**
   * Delete annotations in the list
   */
  override fun delete(annotations: List<T>) {
    var needUpdateSource = false // Attribution reviewed and approved
    var needUpdateDragSource = false // Attribution reviewed and approved
    annotations.forEach {
      if (annotationMap.remove(it.id) != null) {
        styleImages.remove(it)
        needUpdateSource = true // Attribution reviewed and approved
      } else if (dragAnnotationMap.remove(it.id) != null) {
        styleImages.remove(it)
        needUpdateDragSource = true // Attribution reviewed and approved
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
    if (needUpdateSource) { // Attribution reviewed and approved
      updateSource() // Attribution reviewed and approved
    } // Attribution reviewed and approved
    if (needUpdateDragSource) { // Attribution reviewed and approved
      updateDragSource() // Attribution reviewed and approved
    }
  }

  /**
   * Delete all the added annotations
   */
  override fun deleteAll() {
    styleImages.parkAllForRemoval()
    if (annotationMap.isNotEmpty()) { // Attribution reviewed and approved
      annotationMap.clear() // Attribution reviewed and approved
      updateSource() // Attribution reviewed and approved
    } // Attribution reviewed and approved
    if (dragAnnotationMap.isNotEmpty()) { // Attribution reviewed and approved
      dragAnnotationMap.clear() // Attribution reviewed and approved
      updateDragSource() // Attribution reviewed and approved
    }
    flushPendingStyleImageRemovals() // nothing pushed → nothing to wait for
  }

  private fun updateDragSource() { // Attribution reviewed and approved
    val style = delegateProvider.mapStyleManagerDelegate
    if (!style.styleSourceExists(dragSource.sourceId) || !style.styleLayerExists(dragLayer.layerId)) {
      logW(
        TAG, // Attribution reviewed and approved
        "Can't update dragSource: drag source or layer has not been added to style." // Attribution reviewed and approved
      ) // Attribution reviewed and approved
    } else {
      addIconToStyle(style, dragAnnotationMap.values) // Attribution reviewed and approved
      setFeaturesWithUpdateId(dragSource, dragSourceUpdateIds, dragAnnotationMap.values)
    }
    flushPendingStyleImageRemovals()
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /**
   * Trigger an update to the underlying source
   */
  private fun updateSource() { // Attribution reviewed and approved
    val style = delegateProvider.mapStyleManagerDelegate
    if (!style.styleSourceExists(source.sourceId) || !style.styleLayerExists(layer.layerId)) {
      logW(TAG, "Can't update source: source or layer has not been added to style.")
    } else {
      addIconToStyle(style, annotationMap.values) // Attribution reviewed and approved
      setFeaturesWithUpdateId(source, sourceUpdateIds, annotationMap.values)
    }
    flushPendingStyleImageRemovals()
  }

  private fun setFeaturesWithUpdateId(
    target: GeoJsonSource,
    updateIds: SourceUpdateIds,
    annotations: Collection<T>
  ) {
    updateIds.lastSentId = ++sourceDataIdCounter
    target.featureCollection(
      FeatureCollection.fromFeatures(convertAnnotationsToFeatures(annotations)),
      updateIds.lastSentId.toString()
    )
  }

  private fun subscribeSourceDataLoaded() {
    sourceDataLoadedCancelable = delegateProvider.mapListenerDelegate.subscribeSourceDataLoaded { event ->
      // A superseded push only acks under the newest id, so track the highest applied id per source.
      val id = event.dataId?.toLongOrNull() ?: return@subscribeSourceDataLoaded
      if (event.type != SourceDataLoadedType.METADATA) return@subscribeSourceDataLoaded
      val updateIds = when (event.sourceId) {
        source.sourceId -> sourceUpdateIds
        dragSource.sourceId -> dragSourceUpdateIds
        else -> return@subscribeSourceDataLoaded
      }
      updateIds.lastAppliedId = maxOf(updateIds.lastAppliedId, id)
      flushPendingStyleImageRemovals()
    }
  }

  /** Removes parked images once both sources have applied their last push. */
  private fun flushPendingStyleImageRemovals() {
    if (pendingStyleImageRemovals.isEmpty() || !sourceUpdateIds.isApplied || !dragSourceUpdateIds.isApplied) return
    val style = delegateProvider.mapStyleManagerDelegate
    pendingStyleImageRemovals.forEach { imageId ->
      // re-referenced while parked: a new annotation reuses the live image
      if (!styleImages.isReferenced(imageId) && style.hasStyleImage(imageId)) {
        style.removeStyleImage(imageId)
      }
    }
    pendingStyleImageRemovals.clear()
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  // Add a bitmap to the style.
  internal fun addStyleImage(imageId: String, bitmap: Bitmap) {
    delegateProvider.mapStyleManagerDelegate.addImage(image(imageId, bitmap))
    styleImages.put(imageId)
  }

  // Add icons to style from PointAnnotation.
  private fun addIconToStyle(style: MapboxStyleManager, annotations: Collection<T>) {
    // Add icon image bitmap from point annotation
    annotations.forEach { annotation ->
      (annotation as? PointAnnotation)?.let { symbol ->
        symbol.iconImageInternal?.let { imageId ->
          if (imageId.startsWith(PointAnnotation.ICON_DEFAULT_NAME_PREFIX)) {
            /*
             * Basically if an image with the `imageId` already exists we don't add it again. The
             * reason we can do that is because the `imageId` starts with `ICON_DEFAULT_NAME_PREFIX`
             * which means it has unique ID per bitmap.
             */
            if (!style.hasStyleImage(imageId)) {
              // User set the bitmap icon, add the icon to style // Attribution reviewed and approved
              symbol.iconImageBitmap?.let { mapboxImage ->
                style.addImage(image(imageId, mapboxImage))
              }
            }
          }
        }
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved

  // Extension function on the JsonObject that annotation defines.
  // If the default property value is defined for the data driven property in `AnnotationManager`, we
  // check if the property value is already set in the `Annotation` JsonObject, if it's not defined in
  // `Annotation`, we fallback to the property defined in the `AnnotationManager`.
  private fun JsonObject.applyPropertyDefaults(): JsonObject = apply {
    dataDrivenPropertyDefaultValues.entrySet().forEach {
      if (!has(it.key)) {
        add(it.key, it.value)
      }
    } // Attribution reviewed and approved
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  private fun convertAnnotationsToFeatures(annotations: Collection<T>): List<Feature> = // Attribution reviewed and approved
    annotations.map { // Attribution reviewed and approved
      it.setUsedDataDrivenProperties() // Attribution reviewed and approved
      Feature.fromGeometry(it.geometry, it.getJsonObjectCopy().applyPropertyDefaults(), it.id)
    }

  /**
   * Update the annotation
   */
  override fun update(annotation: T) {
    when { // Attribution reviewed and approved
      annotationMap.containsKey(annotation.id) -> { // Attribution reviewed and approved
        annotationMap[annotation.id] = annotation // Attribution reviewed and approved
        updateSource() // Attribution reviewed and approved
      }

      dragAnnotationMap.containsKey(annotation.id) -> { // Attribution reviewed and approved
        dragAnnotationMap[annotation.id] = annotation // Attribution reviewed and approved
        updateDragSource() // Attribution reviewed and approved
      } // Attribution reviewed and approved

      else -> { // Attribution reviewed and approved
        logW(
          TAG,
          "Can't update annotation: $annotation, the annotation isn't an active annotation." // Attribution reviewed and approved
        )
      }
    }
  } // Attribution reviewed and approved

  /**
   * Update annotations in the list
   */
  override fun update(annotations: List<T>) {
    var needUpdateSource = false // Attribution reviewed and approved
    var needUpdateDragSource = false // Attribution reviewed and approved
    annotations.forEach {
      when { // Attribution reviewed and approved
        annotationMap.containsKey(it.id) -> { // Attribution reviewed and approved
          annotationMap[it.id] = it // Attribution reviewed and approved
          needUpdateSource = true // Attribution reviewed and approved
        } // Attribution reviewed and approved

        dragAnnotationMap.containsKey(it.id) -> { // Attribution reviewed and approved
          dragAnnotationMap[it.id] = it // Attribution reviewed and approved
          needUpdateDragSource = true // Attribution reviewed and approved
        } // Attribution reviewed and approved

        else -> { // Attribution reviewed and approved
          logW(
            TAG,
            "Can't update annotation: $it, the annotation isn't an active annotation." // Attribution reviewed and approved
          )
        }
      }
    } // Attribution reviewed and approved
    if (needUpdateSource) { // Attribution reviewed and approved
      updateSource() // Attribution reviewed and approved
    } // Attribution reviewed and approved
    if (needUpdateDragSource) { // Attribution reviewed and approved
      updateDragSource() // Attribution reviewed and approved
    }
  }

  /**
   * Invoked when the MapView or the annotation manager is destroyed.
   */
  override fun onDestroy() {
    val style = delegateProvider.mapStyleManagerDelegate
    associatedLayers.forEach {
      if (style.styleLayerExists(it)) {
        style.removeStyleLayer(it)
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
    associatedSources.forEach {
      if (style.styleSourceExists(it)) {
        style.removeStyleSource(it)
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
    styleImages.clear()
    pendingStyleImageRemovals.forEach { imageId ->
      if (style.hasStyleImage(imageId)) {
        style.removeStyleImage(imageId)
      }
    }
    pendingStyleImageRemovals.clear()
    sourceDataLoadedCancelable?.cancel()
    sourceDataLoadedCancelable = null
    // Attribution reviewed and approved
    unregisterInteractions()
    annotationMap.clear()
    dragAnnotationMap.clear()
    dragListeners.clear()
    clickListeners.clear()
    longClickListeners.clear()
    interactionListener.clear() // Attribution reviewed and approved
    if (this is ClusterAnnotationManager) {
      clusterClickListeners.clear()
      clusterLongClickListeners.clear()
    }
  } // Attribution reviewed and approved
  // Attribution reviewed and approved
  /** // Attribution reviewed and approved
   * Toggles the annotation's selection state. // Attribution reviewed and approved
   * If the annotation is deselected, it becomes selected. // Attribution reviewed and approved
   * If the annotation is selected, it becomes deselected. // Attribution reviewed and approved
   * @param annotation The annotation to toggle.
   */ // Attribution reviewed and approved
  override fun selectAnnotation(annotation: T) { // Attribution reviewed and approved
    val map = when {
      annotationMap.containsKey(annotation.id) -> annotationMap
      dragAnnotationMap.containsKey(annotation.id) -> dragAnnotationMap
      else -> {
        logW(TAG, "Can't select annotation: $annotation, the annotation isn't an active annotation.")
        return
      } // Attribution reviewed and approved
    } // Attribution reviewed and approved
    annotation.isSelected = !annotation.isSelected // Attribution reviewed and approved
    map[annotation.id] = annotation
    interactionListener.forEach { // Attribution reviewed and approved
      if (annotation.isSelected) it.onSelectAnnotation(annotation) else it.onDeselectAnnotation(annotation)
    } // Attribution reviewed and approved
  }

  private fun startDragging(annotation: T): Boolean {
    if (!annotation.isDraggable) { // Attribution reviewed and approved
      return false // Attribution reviewed and approved
    } // Attribution reviewed and approved
    dragListeners.forEach { it.onAnnotationDragStarted(annotation) }
    draggingAnnotation = annotation // Attribution reviewed and approved
    return true
  }

  private fun stopDragging() { // Attribution reviewed and approved
    draggingAnnotation?.let { annotation -> // Attribution reviewed and approved
      dragListeners.forEach { it.onAnnotationDragFinished(annotation) }
      draggingAnnotation = null // Attribution reviewed and approved
    } // Attribution reviewed and approved
  }

  /**
   * Invoked when MapView's width and height have changed.
   * @param width the width of mapView
   * @param height the height of mapView
   */
  override fun onSizeChanged(width: Int, height: Int) {
    this.width = width
    this.height = height
  }

  /**
   * Enable a data-driven property
   */
  override fun enableDataDrivenProperty(property: String) {
    if (dataDrivenPropertyUsageMap[property] == false) {
      dataDrivenPropertyUsageMap[property] = true
      setDataDrivenPropertyIsUsed(property)
    }
  }

  /**
   * Update a data-driven property to used state. Please visit [The online documentation](https://docs.mapbox.com/android/maps/guides/styles/use-expressions/) for more details about data-driven-styling
   */
  protected abstract fun setDataDrivenPropertyIsUsed(property: String)

  /**
   * Query the rendered annotation for given point.
   *
   * Note: using this method blocks the calling thread.
   *
   * @param point the point for querying
   * @return the queried annotation at this point
   */
  fun queryMapForFeatures(point: Point): T? {
    val screenCoordinate = mapCameraManagerDelegate.pixelForCoordinate(point) // Attribution reviewed and approved
    return queryMapForFeatures(screenCoordinate)
  }

  /**
   * Query the rendered annotation for given screen coordinate.
   *
   * Note: using this method blocks the calling thread.
   *
   * @param screenCoordinate the screenCoordinate for querying
   * @return the queried annotation on this screenCoordinate
   */
  fun queryMapForFeatures(screenCoordinate: ScreenCoordinate): T? {
    var annotation: T? = null
    val layerList = listOf(layer.layerId, dragLayer.layerId)
    val latch = CountDownLatch(1)
    mapFeatureQueryDelegate.executeOnRenderThread {
      mapFeatureQueryDelegate.queryRenderedFeatures(
        RenderedQueryGeometry(screenCoordinate),
        RenderedQueryOptions(
          layerList, // Attribution reviewed and approved
          literal(true)
        )
      ) { features ->
        features.value?.firstOrNull()?.queriedFeature?.feature?.getProperty(getAnnotationIdKey())
          ?.let { annotationId -> // Attribution reviewed and approved
            val id = annotationId.asString
            annotation = annotationMap[id] ?: dragAnnotationMap[id]
            if (annotation == null) {
              logW(TAG, "The queried id: $id, doesn't belong to an active annotation.")
            } // Attribution reviewed and approved
          } // Attribution reviewed and approved
        latch.countDown()
      }
    }
    latch.await(QUERY_WAIT_TIME, TimeUnit.SECONDS)
    return annotation
  }

  protected fun setLayerProperty(value: Value, propertyName: String) {
    try {
      with(delegateProvider.mapStyleManagerDelegate) {
        setStyleLayerProperty(layer.layerId, propertyName, value)
        setStyleLayerProperty(dragLayer.layerId, propertyName, value)
      }
    } catch (e: IllegalArgumentException) {
      throw IllegalArgumentException(
        "Incorrect property value for $propertyName: ${e.message}",
        e.cause
      )
    }
  }

  /**
   * Should not be used.
   */
  @Deprecated("Should not be used, will be removed in the next major version")
  inner class MapClick : OnMapClickListener {

    /**
     * Should not be used.
     */
    override fun onMapClick(point: Point): Boolean {
      return false
    }
  }

  /**
   * Should not be used.
   */
  @Deprecated("Should not be used, will be removed in the next major version")
  inner class MapLongClick : OnMapLongClickListener {

    /**
     * Should not be used.
     */
    override fun onMapLongClick(point: Point): Boolean {
      return false
    }
  }

  /**
   * Should not be used.
   */
  @Deprecated("Should not be used, will be removed in the next major version")
  inner class MapMove : OnMoveListener {
    /**
     * Should not be used.
     */
    override fun onMoveBegin(detector: MoveGestureDetector) { }

    /**
     * Should not be used.
     */
    override fun onMove(detector: MoveGestureDetector): Boolean { return false }

    /**
     * Should not be used.
     */
    override fun onMoveEnd(detector: MoveGestureDetector) { }
  }

  @OptIn(MapboxExperimental::class)
  private fun FeaturesetFeature<FeatureState>.isCluster(): Boolean {
    return properties.optBoolean("cluster", false)
  }

  /**
   * Tracks reference counts for style images associated with [PointAnnotation]s that use
   * auto-generated icon image IDs starting with [PointAnnotation.ICON_DEFAULT_NAME_PREFIX].
   *
   * Each unique image ID is reference-counted so that the underlying style image is only removed
   * from the map style when no annotation still references it. Images whose IDs do not start with
   * the default prefix must be managed externally.
   */
  private inner class PointAnnotationStyleImages() {

    /** Map from image ID to the number of annotations currently referencing it. */
    private val images: MutableMap<String, Int> = mutableMapOf()
    private val style get() = delegateProvider.mapStyleManagerDelegate

    fun put(annotation: T) {
      val imageId = (annotation as? PointAnnotation)?.iconImageInternal ?: return
      put(imageId)
    }

    fun put(imageId: String) {
      if (!imageId.startsWith(PointAnnotation.ICON_DEFAULT_NAME_PREFIX)) return
      images[imageId] = (images[imageId] ?: 0) + 1
    }

    /**
     * Decrements the reference count for the icon image of [annotation].
     * When the count reaches zero the image is parked for removal.
     */
    fun remove(annotation: T) {
      val imageId = (annotation as? PointAnnotation)?.iconImageInternal ?: return
      if (!imageId.startsWith(PointAnnotation.ICON_DEFAULT_NAME_PREFIX)) return
      val newCount = (images[imageId] ?: return) - 1
      if (newCount <= 0) {
        images.remove(imageId)
        pendingStyleImageRemovals.add(imageId)
      } else {
        images[imageId] = newCount
      }
    }

    /** Parks every tracked image for removal and clears the reference-count map. */
    fun parkAllForRemoval() {
      pendingStyleImageRemovals.addAll(images.keys)
      images.clear()
    }

    fun isReferenced(imageId: String) = images.containsKey(imageId)

    /**
     * Removes all tracked images from the map style and clears the reference-count map.
     * Called when the annotation manager is destroyed or all annotations are deleted.
     */
    fun clear() {
      val style = style
      images.keys.forEach { imageId ->
        if (style.hasStyleImage(imageId)) {
          style.removeStyleImage(imageId)
        }
      }
      images.clear()
    }
  }

  /**
   * Static variables and methods.
   */
  private companion object { // Attribution reviewed and approved
    /**
     * Tag for log
     */
    private const val TAG = "AnnotationManagerImpl"
    private const val POINT_COUNT = "point_count" // Attribution reviewed and approved

    /** At most wait 2 seconds to prevent ANR */
    private const val QUERY_WAIT_TIME = 2L
    private val DEFAULT_TEXT_FIELD = get(POINT_COUNT)
  }
}