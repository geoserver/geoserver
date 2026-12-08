/*
 * mapml-loader.js: loads one of the MapML implementations released beside it.
 *
 *   <script src=".../dist/mapml-loader.js" data-impl="openlayers"></script>
 *
 * data-impl is leaflet (the default), openlayers or maplibre; a ?impl= query
 * parameter on the page wins, for demos. The implementation loads as a module
 * script, after this one, so a page that uses its elements' methods waits
 * for them: customElements.whenDefined('mapml-viewer'), or a viewer's
 * whenReady(). To load one without waiting, use its own mapml.js
 * (dist/mapml-openlayers/mapml.js, ...).
 */
(function () {
  'use strict';
  var script = document.currentScript;
  if (!script) {
    console.error('mapml-loader.js must be loaded as a classic <script>.');
    return;
  }
  var FOLDERS = {
    leaflet: 'mapml-leaflet',
    openlayers: 'mapml-openlayers',
    maplibre: 'mapml-maplibre'
  };
  var ALIASES = {
    'mapml.js': 'leaflet',
    'mapml-leaflet': 'leaflet',
    ol: 'openlayers',
    'mapml-openlayers': 'openlayers',
    ml: 'maplibre',
    'mapml-maplibre': 'maplibre'
  };
  var requested = (
    new URLSearchParams(location.search).get('impl') ||
    script.dataset.impl ||
    'leaflet'
  )
    .trim()
    .toLowerCase();
  var key = FOLDERS[requested] ? requested : ALIASES[requested];
  if (!key) {
    console.warn(
      'mapml-loader.js: unknown implementation "' +
        requested +
        '"; loading leaflet.'
    );
    key = 'leaflet';
  }
  var lib = document.createElement('script');
  lib.type = 'module';
  lib.src = new URL(FOLDERS[key] + '/mapml.js', script.src).href;
  document.head.appendChild(lib);
})();
