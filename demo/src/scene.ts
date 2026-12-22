import * as T from "three";
import { OrbitControls } from "three/addons/controls/OrbitControls.js";

type Point = { x: number; y: number; z: number };
interface Box {
  position: Point;
  size: Point;
  pivot: Point;
  rotation: Point;
  inflate: number;
  boxUv: boolean;
  faces: Record<string, number[]>;
  turns: Record<string, number>;
}
export interface Scene {
  name: string;
  size: { x: number; y: number };
  bones: { name: string; parent: string; boxes: Box[] }[];
}
const vector = (p: Point) => new T.Vector3(p.x, p.y, p.z);

// BoxGeometry stores four vertices per face in top-left, top-right, bottom-left, bottom-right order.
function geometry(box: Box, atlas: Scene["size"]) {
  const size = vector(box.size).addScalar(2 * box.inflate);
  const geo = new T.BoxGeometry(size.x, size.y, size.z);
  const uv = geo.attributes.uv;
  const indices: number[] = [];
  ["WEST", "EAST", "UP", "DOWN", "SOUTH", "NORTH"].forEach((face, i) => {
    const rect = box.faces[face];
    if (!rect) return;
    const [u, v, right, bottom] = rect;
    const turns =
      (Math.trunc((box.turns[face] ?? 0) / 90) % 4) +
      (box.boxUv && (face === "UP" || face === "DOWN") ? 2 : 0);
    const corners = [
      [u, v],
      [right, v],
      [right, bottom],
      [u, bottom],
    ];
    for (const [vertex, corner] of [0, 1, 3, 2].entries()) {
      const [x, y] = corners[(corner - turns + 4) % 4];
      uv.setXY(4 * i + vertex, x / atlas.x, 1 - y / atlas.y);
    }
    const start = 4 * i;
    indices.push(start, start + 2, start + 1, start + 2, start + 3, start + 1);
  });
  geo.clearGroups();
  geo.setIndex(indices);
  const center = vector(box.position).addScaledVector(vector(box.size), 0.5).sub(vector(box.pivot));
  const r = vector(box.rotation).multiplyScalar(Math.PI / 180);
  geo.translate(center.x, center.y, center.z);
  // Convert the Y-down rotation convention to Three.js Y-up.
  geo.rotateX(-r.x);
  geo.rotateY(r.y);
  geo.rotateZ(-r.z);
  geo.translate(box.pivot.x, box.pivot.y, box.pivot.z);
  return geo;
}

export function mount(canvas: HTMLCanvasElement, data: Scene, texture: string, pose: number[][]) {
  const scene = new T.Scene();
  const camera = new T.PerspectiveCamera(36, 1, 0.01, 10000);
  const nodes = data.bones.map(() => new T.Group());
  const byName = new Map(data.bones.map((b, i) => [b.name, nodes[i]]));
  if (byName.size !== nodes.length) throw Error("Duplicate bone names");
  const root = new T.Group();
  scene.add(root);
  data.bones.forEach((b, i) => {
    const node = nodes[i];
    node.matrixAutoUpdate = false;
    const parent = byName.get(b.parent) ?? root;
    for (let ancestor: T.Object3D | null = parent; ancestor; ancestor = ancestor.parent)
      if (ancestor === node) throw Error("Circular bone hierarchy");
    parent.add(node);
  });
  const renderer = new T.WebGLRenderer({ canvas, antialias: true, alpha: true });
  const controls = new OrbitControls(camera, canvas);
  const draw = () => renderer.render(scene, camera);
  let disposed = false;
  const map = texture
    ? new T.TextureLoader().load(texture, () => {
        if (!disposed) draw();
      })
    : null;
  if (map) {
    map.colorSpace = T.SRGBColorSpace;
    map.magFilter = map.minFilter = T.NearestFilter;
    map.wrapS = map.wrapT = T.RepeatWrapping;
  }
  const material = new T.MeshLambertMaterial({
    map,
    side: T.FrontSide,
    polygonOffset: true,
    alphaTest: 0.1,
    flatShading: true,
  });
  const meshes: T.BoxGeometry[] = [];
  data.bones.forEach((b, i) =>
    b.boxes.forEach((box) => {
      const geo = geometry(box, data.size);
      meshes.push(geo);
      // Resolve coplanar trim in authored order, including across moving bones.
      const mesh = new T.Mesh(geo, material);
      const layer = meshes.length;
      mesh.renderOrder = layer;
      mesh.onBeforeRender = () => {
        material.polygonOffsetUnits = -Math.min(layer, 64);
      };
      nodes[i].add(mesh);
    }),
  );
  const light = new T.DirectionalLight(0xfff4e4, 2.1);
  light.position.set(-4, 8, -6);
  scene.add(light, new T.AmbientLight(0xffffff, 1.9));
  function update(matrices: number[][]) {
    nodes.forEach((node, i) => {
      node.matrix.fromArray(matrices[i]);
      node.matrixWorldNeedsUpdate = true;
    });
    draw();
  }
  update(pose);
  const bounds = new T.Box3().setFromObject(root);
  const center = bounds.getCenter(new T.Vector3());
  const extent = Math.max(1, ...bounds.getSize(new T.Vector3()).toArray());
  // Keep the depth buffer precise as the viewport scales from items to large actors.
  camera.near = extent / 40;
  camera.far = extent * 60;
  controls.minDistance = extent * 0.1;
  controls.maxDistance = extent * 40;
  const grid = new T.GridHelper(extent * 6, 48, 0x69728d, 0x393e53);
  grid.position.set(center.x, bounds.min.y - 0.05, center.z);
  scene.add(grid);
  function reset() {
    controls.target.copy(center);
    camera.position
      .copy(center)
      .addScaledVector(
        new T.Vector3(-0.44, 0.24, -1).normalize(),
        (extent * 2.15) / Math.min(1, camera.aspect),
      );
    controls.update();
    draw();
  }
  const resize = () => {
    camera.aspect = canvas.clientWidth / canvas.clientHeight;
    camera.updateProjectionMatrix();
    renderer.setPixelRatio(Math.min(2, devicePixelRatio));
    renderer.setSize(canvas.clientWidth, canvas.clientHeight, false);
    draw();
  };
  resize();
  reset();
  const observer = new ResizeObserver(resize);
  observer.observe(canvas);
  controls.addEventListener("change", draw);
  return {
    update,
    reset,
    visibility(hidden: Set<string>) {
      nodes.forEach((node, i) => (node.visible = !hidden.has(data.bones[i].name)));
      draw();
    },
    wireframe(on: boolean) {
      material.wireframe = on;
      draw();
    },
    dispose() {
      disposed = true;
      observer.disconnect();
      controls.dispose();
      renderer.resetState();
      meshes.forEach((g) => g.dispose());
      material.dispose();
      map?.dispose();
      grid.dispose();
      renderer.dispose();
    },
  };
}
