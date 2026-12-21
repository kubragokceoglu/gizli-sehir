package com.gizlisehir.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gizlisehir.app.core.Categories
import com.gizlisehir.app.core.LatLngValue
import com.gizlisehir.app.data.model.PlaceSummary
import com.gizlisehir.app.data.model.Province
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.not
import org.maplibre.android.style.expressions.Expression.step
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.toString as exprToString
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** OpenFreeMap: API anahtarı gerektirmeyen, OpenStreetMap verisiyle üretilmiş harita stili. */
const val MAP_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

/** Bu yakınlaştırmanın altında mekan değil il işaretçileri gösterilir. */
const val PROVINCE_ZOOM = 7.5f

/** Rota çizgisi ve durak rengi: haritadaki yeşil/gri tonlardan ayrışan koyu turuncu. */
private const val ROUTE_COLOR = "#B4481A"

private val TURKEY_BOUNDS = LatLngBounds.from(42.2, 44.9, 35.8, 25.6)

/** Kameranın gitmesi gereken alan. [key] değişince kamera yeniden hareket eder. */
data class CameraTarget(
    val minLat: Double, val minLng: Double, val maxLat: Double, val maxLng: Double, val key: Long = System.nanoTime(),
)

data class RouteLine(val points: List<LatLngValue>, val stops: List<Pair<Int, LatLngValue>>)

/**
 * Harita görünümü ve yüklenmiş stili. Keşfet haritası bunu ana gezinme seviyesinde tutar: sekme
 * değişince harita yok edilmez, yalnızca duraklatılır. Geri dönüldüğünde stil, mekanlar ve kamera
 * konumu olduğu gibi kalır (yeniden indirme ve yeniden çizim yok -> takılma yok).
 */
class RetainedMap(context: Context) {
    val mapView: MapView = MapView(context).apply { onCreate(null) }
    internal var map by mutableStateOf<MapLibreMap?>(null)
    internal var style by mutableStateOf<Style?>(null)
    internal var started = false

    // Dinleyiciler bir kez eklenir; en güncel geri çağrılar burada tutulur
    internal var onPlaceClick: (Int) -> Unit = {}
    internal var onProvinceClick: (Int) -> Unit = {}
    internal var onCameraIdle: ((LatLngValue, Double) -> Unit)? = null

    // Aynı veri tekrar verilirse haritaya yeniden yazılmaz; aynı kamera hedefi tekrar uygulanmaz
    internal var shownPlaces: List<PlaceSummary>? = null
    internal var shownProvinces: List<Province>? = null
    internal var appliedCamera: Any? = NOT_APPLIED

    // MapLibre start/stop ve resume/pause çağrılarının dengeli olmasını ister: tekrar edilse de güvenli sarmalayıcılar
    private var isStarted = false
    private var isResumed = false

    internal fun start() { if (!isStarted) { isStarted = true; mapView.onStart() } }
    internal fun resume() { start(); if (!isResumed) { isResumed = true; mapView.onResume() } }
    internal fun pause() { if (isResumed) { isResumed = false; mapView.onPause() } }
    internal fun stop() { pause(); if (isStarted) { isStarted = false; mapView.onStop() } }

    fun destroy() {
        stop()
        mapView.onDestroy()
    }

    internal companion object {
        val NOT_APPLIED = Any()
    }
}

/** Ekran ömrü boyunca yaşayan, ekrandan çıkınca yok edilen harita (rota, detay gibi ekranlar için). */
@Composable
fun rememberRetainedMap(): RetainedMap {
    val context = LocalContext.current
    val retained = remember { RetainedMap(context) }
    DisposableEffect(retained) { onDispose { retained.destroy() } }
    return retained
}

@Composable
fun PlacesMap(
    modifier: Modifier = Modifier,
    places: List<PlaceSummary> = emptyList(),
    provinces: List<Province> = emptyList(),
    cameraTarget: CameraTarget? = null,
    userLocation: LatLngValue? = null,
    route: RouteLine? = null,
    onPlaceClick: (Int) -> Unit = {},
    onProvinceClick: (Int) -> Unit = {},
    onCameraIdle: ((LatLngValue, Double) -> Unit)? = null,
    // Haritanın altını örten alan (ör. alt sayfa); kamera ve atıf bunun üstünde kalır.
    bottomInset: Dp = 0.dp,
    // Haritanın üstünü örten alan (ör. bölge seçici + arama çubuğu)
    topInset: Dp = 0.dp,
    // Verilirse harita bu ekrandan çıkınca yok edilmez (bkz. RetainedMap)
    retained: RetainedMap = rememberRetainedMap(),
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val bottomPx = with(density) { bottomInset.roundToPx() }
    val topPx = with(density) { topInset.roundToPx() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = retained.mapView
    val map = retained.map
    val style = retained.style
    retained.onPlaceClick = onPlaceClick
    retained.onProvinceClick = onProvinceClick
    retained.onCameraIdle = onCameraIdle

    DisposableEffect(lifecycle, retained) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> retained.start()
                Lifecycle.Event.ON_RESUME -> retained.resume()
                Lifecycle.Event.ON_PAUSE -> retained.pause()
                Lifecycle.Event.ON_STOP -> retained.stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) retained.start()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) retained.resume()
        onDispose {
            lifecycle.removeObserver(observer)
            // Yalnızca durdur; yok etme işi tutucunun sahibinde (rememberRetainedMap veya ana gezinme)
            retained.stop()
        }
    }

    LaunchedEffect(retained) {
        if (retained.started) return@LaunchedEffect
        retained.started = true
        mapView.getMapAsync { m ->
            retained.map = m
            m.cameraPosition = CameraPosition.Builder().target(LatLng(39.0, 35.2)).zoom(4.6).build()
            m.uiSettings.isAttributionEnabled = true
            m.uiSettings.isLogoEnabled = true
            m.uiSettings.isRotateGesturesEnabled = false
            m.setStyle(Style.Builder().fromUri(MAP_STYLE_URL)) { s ->
                setupStyle(context, s)
                retained.style = s
            }
            m.addOnMapClickListener { latLng ->
                val point = m.projection.toScreenLocation(latLng)
                val features = m.queryRenderedFeatures(point, "place-icons", "clusters", "province-dots", "province-labels")
                val f = features.firstOrNull() ?: return@addOnMapClickListener false
                when {
                    f.hasProperty("point_count") -> {
                        m.animateCamera(CameraUpdateFactory.newLatLngZoom(latLng, m.cameraPosition.zoom + 2))
                        true
                    }
                    f.hasProperty("province_id") -> {
                        retained.onProvinceClick(f.getNumberProperty("province_id").toInt())
                        true
                    }
                    f.hasProperty("id") -> {
                        retained.onPlaceClick(f.getNumberProperty("id").toInt())
                        true
                    }
                    else -> false
                }
            }
            m.addOnCameraIdleListener {
                val target = m.cameraPosition.target ?: return@addOnCameraIdleListener
                retained.onCameraIdle?.invoke(LatLngValue(target.latitude, target.longitude), m.cameraPosition.zoom)
            }
        }
    }

    LaunchedEffect(style, places) {
        val s = style ?: return@LaunchedEffect
        if (retained.shownPlaces === places) return@LaunchedEffect
        retained.shownPlaces = places
        val features = places.map { p ->
            Feature.fromGeometry(Point.fromLngLat(p.lng, p.lat)).apply {
                addNumberProperty("id", p.id)
                addStringProperty("category", p.category)
                addStringProperty("name", p.name)
            }
        }
        s.getSourceAs<GeoJsonSource>("places")?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    LaunchedEffect(style, provinces) {
        val s = style ?: return@LaunchedEffect
        if (retained.shownProvinces === provinces) return@LaunchedEffect
        retained.shownProvinces = provinces
        val features = provinces.map { p ->
            Feature.fromGeometry(Point.fromLngLat(p.lng, p.lat)).apply {
                addNumberProperty("province_id", p.id)
                addStringProperty("name", p.name)
            }
        }
        s.getSourceAs<GeoJsonSource>("provinces")?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    LaunchedEffect(style, userLocation) {
        val s = style ?: return@LaunchedEffect
        val features = listOfNotNull(userLocation?.let { Feature.fromGeometry(Point.fromLngLat(it.lng, it.lat)) })
        s.getSourceAs<GeoJsonSource>("me")?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    LaunchedEffect(style, route) {
        val s = style ?: return@LaunchedEffect
        val line = route?.takeIf { it.points.size >= 2 }?.let { r ->
            listOf(Feature.fromGeometry(LineString.fromLngLats(r.points.map { Point.fromLngLat(it.lng, it.lat) })))
        } ?: emptyList()
        s.getSourceAs<GeoJsonSource>("route")?.setGeoJson(FeatureCollection.fromFeatures(line))
        val stops = route?.stops?.map { (order, p) ->
            Feature.fromGeometry(Point.fromLngLat(p.lng, p.lat)).apply { addStringProperty("order", order.toString()) }
        } ?: emptyList()
        s.getSourceAs<GeoJsonSource>("route-stops")?.setGeoJson(FeatureCollection.fromFeatures(stops))
    }

    LaunchedEffect(map, style, cameraTarget) {
        val m = map ?: return@LaunchedEffect
        if (style == null) return@LaunchedEffect
        // Sekmeye geri dönüldüğünde aynı hedef tekrar uygulanmaz: kullanıcının kaydırdığı konum korunur
        if (retained.appliedCamera == cameraTarget) return@LaunchedEffect
        retained.appliedCamera = cameraTarget
        val t = cameraTarget
        val bounds = if (t == null) {
            TURKEY_BOUNDS
        } else {
            LatLngBounds.from(t.maxLat, t.maxLng, t.minLat, t.minLng)
        }
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 60, topPx + 40, 60, bottomPx + 40), 900)
    }

    Box(modifier) {
        AndroidView(
            // Saklanan harita önceki ekrana bağlı kalmış olabilir: önce eski ebeveynden ayır
            factory = { (mapView.parent as? ViewGroup)?.removeView(mapView); mapView },
            modifier = Modifier.matchParentSize(),
        )
        // OpenStreetMap atfı her zaman görünür
        Text(
            "© OpenStreetMap katkıcıları · OpenFreeMap",
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF1C2B2D),
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = bottomInset).padding(4.dp)
                .background(Color(0xCCFFFFFF), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

private fun setupStyle(context: Context, style: Style) {
    Categories.all.forEach { c -> style.addImage(c, markerBitmap(context, c)) }

    // İller (uzak yakınlaştırmada)
    style.addSource(GeoJsonSource("provinces", FeatureCollection.fromFeatures(emptyList())))
    style.addLayer(
        CircleLayer("province-dots", "provinces").withProperties(
            PropertyFactory.circleColor("#B4481A"),
            PropertyFactory.circleRadius(7f),
            PropertyFactory.circleStrokeColor("#FFFFFF"),
            PropertyFactory.circleStrokeWidth(2f),
        ).apply { maxZoom = PROVINCE_ZOOM },
    )
    style.addLayer(
        SymbolLayer("province-labels", "provinces").withProperties(
            PropertyFactory.textField(get("name")),
            PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
            PropertyFactory.textSize(11f),
            PropertyFactory.textOffset(arrayOf(0f, 1.3f)),
            PropertyFactory.textColor("#1C2B2D"),
            PropertyFactory.textHaloColor("#FFFFFF"),
            PropertyFactory.textHaloWidth(1.5f),
            PropertyFactory.textOptional(true),
        ).apply { maxZoom = PROVINCE_ZOOM },
    )

    // Mekanlar: kümelenmiş kaynak
    style.addSource(
        GeoJsonSource(
            "places", FeatureCollection.fromFeatures(emptyList()),
            GeoJsonOptions().withCluster(true).withClusterMaxZoom(15).withClusterRadius(48),
        ),
    )
    style.addLayer(
        CircleLayer("clusters", "places").withProperties(
            PropertyFactory.circleColor("#B4481A"),
            PropertyFactory.circleOpacity(0.9f),
            PropertyFactory.circleRadius(step(get("point_count"), literal(16f), stop(10, 20f), stop(50, 26f), stop(200, 32f))),
            PropertyFactory.circleStrokeColor("#FFFFFF"),
            PropertyFactory.circleStrokeWidth(2f),
        ).withFilter(has("point_count")).apply { minZoom = PROVINCE_ZOOM },
    )
    style.addLayer(
        SymbolLayer("cluster-count", "places").withProperties(
            PropertyFactory.textField(exprToString(get("point_count"))),
            PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
            PropertyFactory.textSize(13f),
            PropertyFactory.textColor("#FFFFFF"),
            PropertyFactory.textIgnorePlacement(true),
            PropertyFactory.textAllowOverlap(true),
        ).withFilter(has("point_count")).apply { minZoom = PROVINCE_ZOOM },
    )
    style.addLayer(
        SymbolLayer("place-icons", "places").withProperties(
            PropertyFactory.iconImage(get("category")),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
        ).withFilter(not(has("point_count"))).apply { minZoom = PROVINCE_ZOOM },
    )

    // Kullanıcının konumu (yalnızca ekranda; kaydedilmez). Rota duraklarının altında kalır ki numaraları örtmesin.
    style.addSource(GeoJsonSource("me", FeatureCollection.fromFeatures(emptyList())))
    style.addLayer(
        CircleLayer("me-dot", "me").withProperties(
            PropertyFactory.circleColor("#1A73E8"),
            PropertyFactory.circleRadius(8f),
            PropertyFactory.circleStrokeColor("#FFFFFF"),
            PropertyFactory.circleStrokeWidth(3f),
        ),
    )

    // Rota: beyaz kenarlı kalın çizgi + numaralı büyük duraklar (her harita renginde belirgin)
    style.addSource(GeoJsonSource("route", FeatureCollection.fromFeatures(emptyList())))
    style.addLayer(
        LineLayer("route-casing", "route").withProperties(
            PropertyFactory.lineColor("#FFFFFF"),
            PropertyFactory.lineWidth(10f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    style.addLayer(
        LineLayer("route-line", "route").withProperties(
            PropertyFactory.lineColor(ROUTE_COLOR),
            PropertyFactory.lineWidth(6f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    style.addSource(GeoJsonSource("route-stops", FeatureCollection.fromFeatures(emptyList())))
    style.addLayer(
        CircleLayer("route-stop-dots", "route-stops").withProperties(
            PropertyFactory.circleColor(ROUTE_COLOR),
            PropertyFactory.circleRadius(15f),
            PropertyFactory.circleStrokeColor("#FFFFFF"),
            PropertyFactory.circleStrokeWidth(3f),
        ),
    )
    style.addLayer(
        SymbolLayer("route-stop-numbers", "route-stops").withProperties(
            PropertyFactory.textField(get("order")),
            PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
            PropertyFactory.textSize(14f),
            PropertyFactory.textColor("#FFFFFF"),
            PropertyFactory.textAllowOverlap(true),
            PropertyFactory.textIgnorePlacement(true),
        ),
    )

}

/** Kategori rengi daire + emoji: kategori ikonu. */
private fun markerBitmap(context: Context, category: String): Bitmap {
    val density = context.resources.displayMetrics.density
    val size = (34 * density).toInt()
    val bitmap = createBitmap(size, size)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
    paint.color = Categories.color(category)
    canvas.drawCircle(size / 2f, size / 2f, size / 2f - 2.5f * density, paint)
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 16 * density
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }
    val y = size / 2f - (text.descent() + text.ascent()) / 2
    canvas.drawText(Categories.emoji(category), size / 2f, y, text)
    return bitmap
}
