import { textureURL, type Preview } from "./preview";
import * as T from "three";
import { OrbitControls } from "three/addons/controls/OrbitControls.js";

type Point = { x: number; y: number; z: number };
interface Box {
  texture?: string;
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
  bones: { name: string; pivot: Point; parent: string; boxes: Box[] }[];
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

type Tint = { red?: number; green?: number; blue?: number; alpha?: number };
interface Layer {
  geometry: string;
  textures: string[];
  materials: Record<string, string>;
  hidden: string[];
  unlit: boolean;
  light: number;
  uv: number[];
  colors: Record<string, Tint>;
}
interface Effect {
  kind: "sound" | "particle";
  id: string;
  locator: string;
  attached: boolean;
}
export interface Frame {
  poses: Record<string, number[][]>;
  locators: Record<string, Record<string, number[]>>;
  layers?: Layer[];
  effects: Effect[];
  state: string;
}
type Surface = T.MeshBasicMaterial | T.MeshLambertMaterial;
type Part = { scene: Scene; matrices: number[][]; url?: string; grip: number };

function surface(
  preview: Preview,
  id: string,
  url: string | undefined,
  unlit: boolean,
  overlay: boolean,
  ready: () => void,
) {
  const flags = preview.materials[id];
  const features = [...(flags?.defines ?? []), ...(flags?.states ?? [])].join(" ").toLowerCase();
  const map = url ? new T.TextureLoader().load(url, ready) : null;
  if (map) {
    map.colorSpace = T.SRGBColorSpace;
    map.magFilter = map.minFilter = T.NearestFilter;
    map.wrapS = map.wrapT = T.RepeatWrapping;
  }
  const translucent =
    overlay || /blending|translucent/.test(features) || /alphablend|translucent/.test(id);
  const Material =
    unlit || /emissive|unlit/.test(features + " " + id)
      ? T.MeshBasicMaterial
      : T.MeshLambertMaterial;
  const material = new Material({
    map,
    transparent: translucent,
    alphaTest: translucent ? 0.001 : 0.1,
    depthWrite: !translucent && !features.includes("disabledepthwrite"),
    side: /disableculling|double_side/.test(features + " " + id) ? T.DoubleSide : T.FrontSide,
    blending: flags?.blendDestination === "One" ? T.AdditiveBlending : T.NormalBlending,
    depthTest: !features.includes("disabledepthtest"),
    depthFunc:
      flags?.depthFunction === "Equal"
        ? T.EqualDepth
        : flags?.depthFunction === "Always"
          ? T.AlwaysDepth
          : T.LessEqualDepth,
    polygonOffset: true,
  });
  material.userData.translucent = translucent;
  material.userData.depthWrite = material.depthWrite;
  if (/glint|enchanted/.test(id) && material instanceof T.MeshLambertMaterial)
    material.emissive.setHex(0x482066);
  return material;
}

function shade(material: Surface, layer: Layer) {
  const tint = layer.colors.color;
  material.color.setRGB(tint?.red ?? 1, tint?.green ?? 1, tint?.blue ?? 1);
  const overlay = layer.colors.overlay_color;
  if (overlay)
    material.color.lerp(
      new T.Color(overlay.red ?? 1, overlay.green ?? 1, overlay.blue ?? 1),
      overlay.alpha ?? 1,
    );
  material.color.multiplyScalar(layer.light);
  material.opacity = tint?.alpha ?? 1;
  const transparent = material.userData.translucent || material.opacity < 1;
  if (transparent !== material.transparent) {
    material.transparent = transparent;
    material.depthWrite = material.userData.depthWrite && !transparent;
    material.needsUpdate = true;
  }
  if (material.map) {
    const [u, v, w, h] = layer.uv;
    material.map.repeat.set(w, h);
    material.map.offset.set(u, 1 - v - h);
  }
}

export function mount(canvas: HTMLCanvasElement, preview: Preview, initial: Frame) {
  const scene = new T.Scene();
  const camera = new T.PerspectiveCamera(36, 1, 0.01, 10000);
  const renderer = new T.WebGLRenderer({ canvas, antialias: true, alpha: true });
  const controls = new OrbitControls(camera, canvas);
  const root = new T.Group();
  const equipment = new T.Group();
  const markers = new T.Group();
  const light = new T.DirectionalLight(0xfff4e4, 2.1);
  light.position.set(-4, 8, -6);
  scene.add(root, equipment, markers, light, new T.AmbientLight(0xffffff, 1.9));
  let disposed = false,
    wire = false,
    hidden = new Set<string>(),
    anchor = "",
    sound = false;
  const draw = () => {
    if (!disposed) renderer.render(scene, camera);
  };
  const passes: { node: T.Group; bone: string; index: number; layer: number }[] = [];
  const surfaces = new Map<string, { material: Surface; layer: number }>();
  const axes = new Map<string, T.AxesHelper>();
  const anchors = new Map<string, T.Matrix4>();
  const sounds = new Set<HTMLAudioElement>();
  const sparks = new Map<
    T.Mesh<T.SphereGeometry, T.MeshBasicMaterial>,
    { end: number; locator?: string }
  >();
  let angle = 0,
    previousTime = 0;
  let signature = "",
    latest = initial,
    summary = "";
  markers.visible = false;
  equipment.matrixAutoUpdate = false;

  function clear(group: T.Group) {
    group.traverse((object) => {
      if (object instanceof T.Mesh) {
        object.geometry.dispose();
        if (group === equipment) {
          object.material.map?.dispose();
          object.material.dispose();
        }
      }
    });
    group.clear();
    if (group === root) {
      for (const { material } of surfaces.values()) {
        material.map?.dispose();
        material.dispose();
      }
      surfaces.clear();
      passes.length = 0;
    }
  }

  function build(layers: Layer[]) {
    clear(root);
    let order = 0;
    layers.forEach((layer, l) => {
      const data = preview.scenes.find((s) => s.name === layer.geometry);
      if (!data) return;
      const paths = layer.textures.length ? layer.textures : [""];
      paths.forEach((path, pass) => {
        const texture = textureURL(preview.pack, path);
        if (pass > 0 && !texture) return;
        data.bones.forEach((bone, i) => {
          const node = new T.Group();
          node.matrixAutoUpdate = false;
          passes.push({ node, bone: bone.name, index: i, layer: l });
          root.add(node);
          const id = layer.materials[bone.name] ?? "";
          for (const box of bone.boxes) {
            const alias = box.texture && preview.data?.textures?.[box.texture];
            const named =
              alias && preview.follow && pass === 0 ? textureURL(preview.pack, alias) : undefined;
            const key = JSON.stringify([l, pass, id, named ? alias : ""]);
            let entry = surfaces.get(key);
            if (!entry) {
              const material = surface(
                preview,
                id,
                named ?? texture ?? preview.fallback,
                layer.unlit,
                pass > 0 || l > 0,
                draw,
              );
              material.wireframe = wire;
              entry = { material, layer: l };
              surfaces.set(key, entry);
            }
            const mesh = new T.Mesh(geometry(box, data.size), entry.material);
            const priority = ++order;
            mesh.renderOrder = priority;
            mesh.onBeforeRender = () => {
              mesh.material.polygonOffsetUnits = -Math.min(priority, 64) - pass - l;
            };
            node.add(mesh);
          }
        });
      });
    });
  }

  function position(frame: Frame, layers: Layer[]) {
    anchors.clear();
    for (const layer of layers) {
      const id = layer.geometry;
      for (const [name, matrix] of Object.entries(frame.locators[id] ?? {}))
        anchors.set(name, new T.Matrix4().fromArray(matrix));
      const data = preview.scenes.find((s) => s.name === id);
      data?.bones.forEach((bone, i) => {
        const p = bone.pivot;
        anchors.set(
          "Bone · " + bone.name,
          new T.Matrix4()
            .fromArray(frame.poses[id][i])
            .multiply(new T.Matrix4().makeTranslation(p.x, p.y, p.z)),
        );
      });
    }
    for (const marker of axes.values()) marker.visible = false;
    for (const [name, matrix] of anchors) {
      if (name.startsWith("Bone · ") && name !== anchor) continue;
      let marker = axes.get(name);
      if (!marker) {
        marker = new T.AxesHelper(3);
        marker.matrixAutoUpdate = false;
        axes.set(name, marker);
        markers.add(marker);
      }
      marker.visible = true;
      marker.matrix.copy(matrix);
      marker.matrixWorldNeedsUpdate = true;
    }
    const transform = anchors.get(anchor);
    equipment.visible = !!transform;
    if (transform) {
      equipment.matrix.copy(transform).multiply(new T.Matrix4().makeRotationZ(angle));
      equipment.matrixWorldNeedsUpdate = true;
    }
  }

  function stopSounds() {
    for (const audio of sounds) audio.pause();
    sounds.clear();
  }

  function effects(frame: Frame, time: number) {
    for (const [mesh, particle] of sparks) {
      if (time < previousTime || time >= particle.end) {
        scene.remove(mesh);
        mesh.geometry.dispose();
        mesh.material.dispose();
        sparks.delete(mesh);
      } else if (particle.locator) {
        const matrix = anchors.get(particle.locator);
        if (matrix) mesh.position.setFromMatrixPosition(matrix);
      }
    }
    if (time < previousTime) stopSounds();
    for (const effect of frame.effects) {
      if (effect.kind === "sound") {
        const name = preview.data?.sound_effects?.[effect.id] ?? effect.id;
        const url = preview.pack.sounds?.[preview.pack.soundNames?.[name] ?? name];
        if (sound && url && sounds.size < 16) {
          const audio = new Audio(url);
          sounds.add(audio);
          audio.onended = () => sounds.delete(audio);
          audio.play().catch(() => sounds.delete(audio));
        }
      } else if (sparks.size < 64) {
        const id = preview.data?.particle_effects?.[effect.id] ?? effect.id;
        const components = preview.pack.particles?.[id] as
          | Record<string, { color?: number[]; max_lifetime?: number }>
          | undefined;
        const rgb = components?.["minecraft:particle_appearance_tinting"]?.color;
        const lifetime = Number(
          components?.["minecraft:particle_lifetime_expression"]?.max_lifetime,
        );
        const color =
          Array.isArray(rgb) && rgb.every(Number.isFinite)
            ? new T.Color().fromArray(rgb)
            : new T.Color(0xffce61);
        const spark = new T.Mesh(
          new T.SphereGeometry(0.55, 8, 6),
          new T.MeshBasicMaterial({ color }),
        );
        const matrix = anchors.get(effect.locator);
        if (matrix) spark.position.setFromMatrixPosition(matrix);
        sparks.set(spark, {
          end: time + (lifetime > 0 ? Math.min(lifetime, 10) : 0.45),
          locator: effect.attached ? effect.locator : undefined,
        });
        scene.add(spark);
      }
    }
  }

  const fallback: Layer = {
    geometry: preview.scenes[0].name,
    materials: {},
    hidden: [],
    textures: [],
    uv: [0, 0, 1, 1],
    colors: {},
    light: 1,
    unlit: false,
  };
  function update(frame: Frame, time: number) {
    latest = frame;
    const layers = preview.follow && frame.layers ? frame.layers : [fallback];
    const next = JSON.stringify(layers.map((l) => [l.geometry, l.textures, l.materials, l.unlit]));
    if (signature !== next) {
      build(layers);
      signature = next;
    }
    for (const pass of passes) {
      const layer = layers[pass.layer];
      pass.node.matrix.fromArray(frame.poses[layer.geometry][pass.index]);
      pass.node.matrixWorldNeedsUpdate = true;
      pass.node.visible = !hidden.has(pass.bone) && !layer.hidden.includes(pass.bone);
    }
    for (const entry of surfaces.values()) shade(entry.material, layers[entry.layer]);
    position(frame, layers);
    effects(frame, time);
    previousTime = time;
    draw();
    summary = layers
      .map((layer) =>
        [
          layer.geometry,
          ...new Set(layer.textures.filter((path) => path && textureURL(preview.pack, path))),
          ...new Set(Object.values(layer.materials)),
        ]
          .filter(Boolean)
          .join(" · "),
      )
      .join(" / ");
  }
  update(initial, 0);
  const bounds = new T.Box3().setFromObject(root);
  if (bounds.isEmpty()) bounds.setFromCenterAndSize(new T.Vector3(), new T.Vector3(16, 16, 16));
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
    summary: () => summary,
    active: () => (preview.follow ? latest.layers?.[0] : undefined),
    angle(degrees: number) {
      angle = (degrees * Math.PI) / 180;
      position(latest, preview.follow && latest.layers ? latest.layers : [fallback]);
      draw();
    },
    anchors: () => [...anchors.keys()],
    markers(show: boolean) {
      markers.visible = show;
      draw();
    },
    sound(enable: boolean) {
      sound = enable;
      if (!enable) stopSounds();
    },
    equip(name: string, part?: Part) {
      anchor = name;
      clear(equipment);
      if (part) {
        const material = surface(preview, "", part.url, false, false, draw);
        part.scene.bones.forEach((bone, i) =>
          bone.boxes.forEach((box) => {
            const mesh = new T.Mesh(geometry(box, part.scene.size), material);
            mesh.matrixAutoUpdate = false;
            mesh.matrix
              .makeTranslation(0, -part.grip, 0)
              .multiply(new T.Matrix4().fromArray(part.matrices[i]));
            equipment.add(mesh);
          }),
        );
      }
      position(latest, preview.follow && latest.layers ? latest.layers : [fallback]);
      draw();
    },
    visibility(names: Set<string>) {
      hidden = names;
      const layers = preview.follow && latest.layers ? latest.layers : [fallback];
      for (const pass of passes)
        pass.node.visible =
          !hidden.has(pass.bone) && !layers[pass.layer].hidden.includes(pass.bone);
      draw();
    },
    wireframe(on: boolean) {
      wire = on;
      for (const { material } of surfaces.values()) material.wireframe = on;
      draw();
    },
    dispose() {
      disposed = true;
      observer.disconnect();
      controls.dispose();
      renderer.resetState();
      clear(root);
      clear(equipment);
      for (const marker of axes.values()) marker.dispose();
      for (const mesh of sparks.keys()) {
        mesh.geometry.dispose();
        mesh.material.dispose();
      }
      stopSounds();
      grid.dispose();
      renderer.dispose();
    },
  };
}
