// Glyvor's lightweight bridge around the MIT-licensed SkinView3D library.
const container = document.getElementById("skin-container");
const width = () => container.clientWidth || window.innerWidth || 320;
const height = () => container.clientHeight || window.innerHeight || 270;
const viewer = new skinview3d.SkinViewer({
  canvas: document.createElement("canvas"),
  width: width(),
  height: height(),
  background: null
});
container.appendChild(viewer.canvas);
viewer.controls.enableRotate = true;
viewer.controls.enableZoom = false;
viewer.controls.enablePan = false;
viewer.animation = new skinview3d.IdleAnimation();

function loadSkinAndCape(skinUrl, model, capeUrl) {
  if (skinUrl) viewer.loadSkin(skinUrl, { model: model || "auto-detect" });
  else viewer.loadSkin(null);
  if (capeUrl) viewer.loadCape(capeUrl);
  else viewer.loadCape(null);
}
function loadSkin(skinUrl, model) {
  if (skinUrl) viewer.loadSkin(skinUrl, { model: model || "auto-detect" });
}
function loadCape(capeUrl) {
  if (capeUrl) viewer.loadCape(capeUrl);
  else viewer.loadCape(null);
}
function resize() {
  const w = width(), h = height();
  if (w > 0 && h > 0) { viewer.width = w; viewer.height = h; }
}
window.addEventListener("resize", resize);
container.addEventListener("dblclick", () => {
  viewer.camera.position.set(0, 20, 60);
  viewer.controls.target.set(0, 16, 0);
  viewer.controls.update();
});
setTimeout(resize, 100);
setTimeout(resize, 500);
