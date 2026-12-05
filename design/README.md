# cfucli window design (FXML)

The approved window design (PRP 000R, sketch round 5) as FXML screens with dummy data, to open and edit in SceneBuilder. No controllers and no live data yet: that is the implementation step.

- `src/main/resources/cfucli/design/` holds one FXML per screen (`01-home.fxml` to `14-tray.fxml`) and four shared parts they include: `rail.fxml` (outer tab strip), `connrail.fxml` (tabs inside a connection), `setrail.fxml` (settings pages), `statusbar.fxml`. Open any screen in SceneBuilder from that folder so the includes and `design.css` resolve.
- `design.css` is the whole look (dark); `light.css` is added for the light theme (`01b-home-light.fxml`). At run time AtlantaFX Primer Dark or Primer Light sits underneath.
- A screen marks which tab is selected with properties on its root (`outer`, `inner`, `set`), the status-bar keys with `keys`, and `signed="false"` for the signed-out state. `Render` applies them; a real controller will do the same from live data.
- `mvn -q compile exec:java` renders every screen to `png/`. Open `png/index.html` to see them all.

This folder is not a module of the cfucli build, so nothing here reaches the released jar.
