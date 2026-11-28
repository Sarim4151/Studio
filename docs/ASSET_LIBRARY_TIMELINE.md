# Imported asset library and timeline placement

The Asset Library is the bridge between downloaded/local media and editable scenes.

## Supported placements

- Images and image textures create a provenance-linked SceneImage plus an editable IMAGE track/layer.
- Video assets create a VIDEO track/layer and media clip. Duration and dimensions are read from the local file when Android can extract them.
- Audio assets create an AUDIO track/layer and media clip. Duration is read when available.
- All placements point to the app-private asset copy, not a temporary DownloadManager file or an external provider URL.
- Project history/autosave records the resulting timeline changes.

## Workflow

1. Search the Online Asset Library or import a file.
2. Queue and complete downloads; use Check downloads to import them into the app-private catalogue.
3. Open Asset library, filter by media type and add a selected asset to the current scene.
4. Review its provenance and licence metadata before publication.

The current attachment action places an asset at the beginning of the first scene. Full drag-and-drop placement, multi-scene targeting and asset relinking are future editor improvements. Models, archives, fonts and other unsupported types remain in the catalogue but cannot yet be placed on the timeline.
