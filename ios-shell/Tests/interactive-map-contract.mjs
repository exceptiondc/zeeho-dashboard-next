// Static checks for the MapKit boundary shared by both detail maps (vehicle location and ride replay).
// Pinch feel itself still needs a device: this file only proves replay is not routed to a snapshot.
import { readFileSync } from 'node:fs';
import assert from 'node:assert/strict';
const src = (target, path) => readFileSync(new URL('../../app-shell/composeApp/src/' + target + 'Main/kotlin/io/github/lswlc33/zeehocoui/' + path, import.meta.url), 'utf8');
const host = src('ios', 'platform/IosHistoryHostPort.kt');
const common = src('common', 'ui/AndroidRideTrack.kt');
const map = host.slice(host.indexOf('override fun MapSurface'), host.indexOf('private fun IosStaticSnapshotMap'));
const update = host.slice(host.indexOf('fun updateMapView'), host.indexOf('fun requestLocation'));

// Replay reaches MKMapView; only the non-interactive cards still take the snapshot path.
assert.ok(map.includes('if (request.track.isNotEmpty() && !request.rideVisible) return'));
assert.ok(map.includes('if (!request.interactive) {') && map.includes('UIKitView('), 'Interactive routes must reach MKMapView, including replay');
assert.ok(host.includes('IosMapSnapshotRenderer.render(request, widthPt, heightPt, isDark)'), 'Static previews still render snapshots');
assert.ok(!host.includes('renderTrack(') && !host.includes('playheadKey'), 'Playback must never drive snapshot generation');
assert.ok(host.includes('mapView.zoomEnabled = interactive') && host.includes('mapView.scrollEnabled = interactive'));
assert.ok(host.includes('mapView.userInteractionEnabled = interactive'));
assert.ok(!host.includes('val trackKey = request.track.hashCode()'), 'Do not hash the full route per frame');
assert.ok(update.includes('if (request.track !== lastTrack)'), 'Route overlays rebuild only for a new point list');
assert.ok(host.includes('val existing = playheadAnnotation') && host.includes('existing.setCoordinate('), 'Reuse the moving marker');

const holder = host.slice(host.indexOf('private class IosMapHolder'), host.indexOf('private class LayoutAwareMapView'));
const delegate = host.slice(host.indexOf('private class IosMapViewDelegate'), host.indexOf('private class IosLocationDelegate'));
const directions = holder.slice(holder.indexOf('private fun updateWalkingDirections'), holder.indexOf('private fun bearingDegrees'));
const clearDirections = holder.slice(holder.indexOf('private fun clearWalkingDirections'), holder.indexOf('private fun updateWalkingDirections'));
const endpointUpsert = holder.slice(holder.indexOf('private fun upsertTrackAnnotation'), holder.indexOf('private fun centerOn'));
const trackUpdate = update.slice(update.indexOf('if (request.track !== lastTrack)'), update.indexOf('// 3. Playhead marker'));
assert.match(holder, /private var startAnnotation: MKPointAnnotation\? = null/);
assert.match(holder, /private var endAnnotation: MKPointAnnotation\? = null/);
assert.match(update, /val validTrack = request\.track\.filter\(::isValidTrackPoint\)/, 'Endpoints use valid request.track points');
assert.match(update, /startAnnotation = upsertTrackAnnotation\([\s\S]*?title = "轨迹起点"/);
assert.match(update, /endAnnotation = upsertTrackAnnotation\([\s\S]*?title = "轨迹终点"/);
assert.match(update, /val endpoints = rideTrackEndpoints\(validTrack\)/, 'Endpoints share the common valid-point policy');
assert.match(update, /endpoints\.getOrNull\(1\)/, 'A one-point or coincident track omits the overlapping end annotation');
assert.match(common, /internal fun rideTrackEndpoints\(points: List<HistoryMapPoint>\)/, 'Shared endpoint policy is defined in common map code');
assert.match(trackUpdate, /activeDirections\?\.cancel\(\)[\s\S]*activeDirections = null[\s\S]*startAnnotation\?\.let[\s\S]*endAnnotation\?\.let/, 'Track changes cancel obsolete route requests and clear old endpoint markers');
assert.match(endpointUpsert, /val annotation = existing \?\: MKPointAnnotation\(\)[\s\S]*annotation\.setCoordinate[\s\S]*if \(existing == null\) mapView\.addAnnotation/, 'Endpoint annotations update in place');
assert.match(delegate, /viewForAnnotation: MKAnnotationProtocol\): MKAnnotationView\?/);
assert.match(delegate, /viewForAnnotation is MKUserLocation[\s\S]*AnnotationStyle\("user", "location\.fill"/, 'Keep and distinguish the user location');
assert.match(delegate, /UIImage\.systemImageNamed\(style\.symbol\)/, 'Use a custom small icon rather than the default pin');
assert.match(delegate, /"轨迹起点"[\s\S]*"轨迹终点"[\s\S]*"回放位置"[\s\S]*"车辆位置"/);
for (const symbol of ['"start", "flag.fill"', '"end", "flag.checkered"', '"playhead", "play.fill"', '"vehicle", "car.fill"', '"user", "location.fill"']) {
  assert.ok(delegate.includes(symbol), 'Missing distinct annotation symbol: ' + symbol);
}
assert.match(host, /mapView\.showsPointsOfInterest = true/, 'Nearby map points remain visible');
assert.match(update, /mapView\.showsUserLocation = request\.mode == HistoryMapMode\.Me \|\| request\.mode == HistoryMapMode\.Both/);
assert.match(holder, /point\.latitude in -90\.0\.\.90\.0[\s\S]*point\.longitude in -180\.0\.\.180\.0/, 'Reject out-of-range track annotations');
assert.match(delegate, /view\.setFrame\(CGRectMake\(0\.0, 0\.0, 24\.0, 24\.0\)\)/, 'Custom marker view keeps the original frame size (MKAnnotationView has setFrame, not a Kotlin frame property)');
assert.match(holder, /val carWgs = if \(lat != null && lon != null\) gcj02ToWgs84\(lat, lon\)/);
assert.match(holder, /lastUserCoord = wgsLat to wgsLon/, 'CoreLocation remains WGS-84 for MapKit');
assert.match(holder, /onResult = \{ wgsLat, wgsLon ->[\s\S]*?val \(gcjLat, gcjLon\) = wgs84ToGcj02\(wgsLat, wgsLon\)/, 'Only the shared location payload converts CoreLocation back to GCJ-02');
assert.match(directions, /source = MKMapItem\([\s\S]*userWgs\.first[\s\S]*destination = MKMapItem\([\s\S]*carWgs\.first/, 'Walking route runs user to car in WGS-84');
assert.match(directions, /clearWalkingDirections\(mapView\)/, 'Changed endpoints clear/cancel the prior walking route');
assert.match(clearDirections, /activeDirections\?\.cancel\(\)[\s\S]*activeDirections = null[\s\S]*walkingRouteOverlay\?\.let \{ mapView\.removeOverlay\(it\) \}[\s\S]*walkingRouteOverlay = null/);
assert.match(host, /private fun gcj02ToWgs84\(gcjLat: Double, gcjLon: Double\)/);
assert.match(host, /wgs84ToGcj02\(wgsLat, wgsLon\)/, 'Invert WGS-84 to GCJ-02 for the shared location payload');
assert.match(host, /return \(wgsLat \+ dLat\) to \(wgsLon \+ dLon\)/, 'WGS-84 to GCJ-02 adds the transform offset');
assert.match(host, /val \(mappedLat, mappedLon\) = wgs84ToGcj02\(wgsLat, wgsLon\)[\s\S]*val latError = mappedLat - gcjLat[\s\S]*wgsLat -= latError/, 'GCJ-02 to WGS-84 iteratively inverts the transform');
assert.match(host, /request\.followPlayhead/, 'Replay follow-camera updates remain wired');
console.log('PASS iOS interactive map / static previews (source contract only)');
