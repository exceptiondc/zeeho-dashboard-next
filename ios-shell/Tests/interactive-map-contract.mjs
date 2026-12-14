// Static checks for the MapKit boundary shared by both detail maps (vehicle location and ride replay).
// Pinch feel itself still needs a device: this file only proves replay is not routed to a snapshot.
import { readFileSync } from 'node:fs';
import assert from 'node:assert/strict';
const src = (target, path) => readFileSync(new URL('../../app-shell/composeApp/src/' + target + 'Main/kotlin/io/github/lswlc33/zeehocoui/' + path, import.meta.url), 'utf8');
const host = src('ios', 'platform/IosHistoryHostPort.kt');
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
console.log('PASS iOS interactive map / static previews (source contract only)');
