import { type Preview } from "./preview";
import { textureURL } from "./textures";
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
  instances: Record<string, string>;
  faces: Record<string, number[]>;
  turns: Record<string, number>;
}
type Vertex = { position: Point; normal: Point; u: number; v: number };
export interface Scene {
  name: string;
  size: { x: number; y: number };
  bounds: {
    visible_bounds_width?: number;
    visible_bounds_height?: number;
    visible_bounds_offset?: number[];
  };
  display: Record<string, { rotation: number[]; translation: number[]; scale: number[] }>;
  bones: {
    bounds?: { minX: number; minY: number; minZ: number; maxX: number; maxY: number; maxZ: number };
    name: string;
    pivot: Point;
    parent: string;
    boxes: Box[];
    polygons: Vertex[][];
  }[];
}
const vector = (p: Point) => new T.Vector3(p.x, p.y, p.z);

// BoxGeometry stores four vertices per face in top-left, top-right, bottom-left, bottom-right order.
function geometry(box: Box, atlas: Scene["size"], instance: string) {
  const size = vector(box.size).addScalar(2 * box.inflate);
  const geo = new T.BoxGeometry(size.x, size.y, size.z);
  const uv = geo.attributes.uv;
  const indices: number[] = [];
  ["WEST", "EAST", "UP", "DOWN", "SOUTH", "NORTH"].forEach((face, i) => {
    const rect = box.faces[face];
    if (!rect || (box.instances[face] ?? "") !== instance) return;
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
  uv: Float32Array | number[];
  colors: Record<string, Tint>;
}
interface Effect {
  kind: "sound" | "particle";
  id: string;
  locator: string;
  attached: boolean;
}
export interface Frame {
  item?: string;
  finished: boolean;
  hideItem: boolean;
  hurt: boolean;
  onFire: boolean;
  poses: Record<string, Float32Array[]>;
  locators: Record<string, Record<string, Float32Array>>;
  layers?: Layer[];
  effects: Effect[];
  state: string;
}
type Surface = T.MeshBasicMaterial | T.MeshLambertMaterial;
function polygons(faces: Vertex[][]) {
  const vertices: number[] = [],
    normals: number[] = [],
    uv: number[] = [];
  for (const face of faces) {
    for (const i of face.length === 4 ? [0, 1, 2, 0, 2, 3] : [0, 1, 2]) {
      const { position: p, normal: n, u, v } = face[i];
      vertices.push(p.x, p.y, p.z);
      normals.push(n.x, n.y, n.z);
      uv.push(u, 1 - v);
    }
  }
  const geo = new T.BufferGeometry();
  geo.setAttribute("position", new T.Float32BufferAttribute(vertices, 3));
  geo.setAttribute("normal", new T.Float32BufferAttribute(normals, 3));
  geo.setAttribute("uv", new T.Float32BufferAttribute(uv, 2));
  return geo;
}

const factors: Record<string, T.BlendingDstFactor> = {
  Zero: T.ZeroFactor,
  One: T.OneFactor,
  SrcAlpha: T.SrcAlphaFactor,
  OneMinusSrcAlpha: T.OneMinusSrcAlphaFactor,
  DstAlpha: T.DstAlphaFactor,
  OneMinusDstAlpha: T.OneMinusDstAlphaFactor,
  SrcColor: T.SrcColorFactor,
  OneMinusSrcColor: T.OneMinusSrcColorFactor,
  DstColor: T.DstColorFactor,
  OneMinusDstColor: T.OneMinusDstColorFactor,
};
const depth: Record<string, T.DepthModes> = {
  Never: T.NeverDepth,
  Less: T.LessDepth,
  Equal: T.EqualDepth,
  LessEqual: T.LessEqualDepth,
  Greater: T.GreaterDepth,
  NotEqual: T.NotEqualDepth,
  GreaterEqual: T.GreaterEqualDepth,
  Always: T.AlwaysDepth,
};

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
  const hints = flags ? features : id.toLowerCase();
  const custom = !!(flags?.blendSource || flags?.blendDestination);
  const translucent = overlay || custom || /blending|translucent|alphablend/.test(hints);
  const Material =
    unlit || /emissive|unlit/.test(hints) ? T.MeshBasicMaterial : T.MeshLambertMaterial;
  const material = new Material({
    map,
    transparent: translucent,
    alphaTest: translucent ? 0.001 : 0.1,
    depthWrite: !translucent && !features.includes("disabledepthwrite"),
    side: /disableculling|double_side/.test(hints) ? T.DoubleSide : T.FrontSide,
    blending: custom ? T.CustomBlending : T.NormalBlending,
    blendSrc: factors[flags?.blendSource ?? ""] ?? T.SrcAlphaFactor,
    blendDst: factors[flags?.blendDestination ?? ""] ?? T.OneMinusSrcAlphaFactor,
    depthTest: !features.includes("disabledepthtest"),
    depthFunc: depth[flags?.depthFunction ?? ""] ?? T.LessEqualDepth,
    polygonOffset: true,
  });
  material.userData.translucent = translucent;
  material.userData.depthWrite = material.depthWrite;
  if (!flags && /glint|enchanted/.test(id) && material instanceof T.MeshLambertMaterial)
    material.emissive.setHex(0x482066);
  return material;
}

function shade(material: Surface, layer: Layer, frame: Frame) {
  const tint = layer.colors.color;
  material.color.setRGB(tint?.red ?? 1, tint?.green ?? 1, tint?.blue ?? 1);
  for (const overlay of [
    layer.colors.overlay_color,
    frame.hurt && (layer.colors.is_hurt_color ?? layer.colors.hurt_color),
    frame.onFire && layer.colors.on_fire_color,
  ]) {
    if (overlay)
      material.color.lerp(
        new T.Color(overlay.red ?? 1, overlay.green ?? 1, overlay.blue ?? 1),
        overlay.alpha ?? 1,
      );
  }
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

function modelGroup(root: T.Group, preview: Preview, draw: () => void, unlit = false) {
  const overrides = new Map<string, string>();
  let signature = "",
    wire = false,
    hidden = new Set<string>();
  const passes: { node: T.Group; bone: string; index: number; layer: number }[] = [];
  const surfaces = new Map<string, { material: Surface; layer: number }>();
  function clear() {
    root.traverse((object) => {
      if (object instanceof T.Mesh) object.geometry.dispose();
    });
    root.clear();
    for (const { material } of surfaces.values()) {
      material.map?.dispose();
      material.dispose();
    }
    surfaces.clear();
    passes.length = 0;
  }

  function build(layers: Layer[]) {
    clear();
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

          for (const box of bone.polygons.length ? [...bone.boxes, undefined] : bone.boxes) {
            const groups = box
              ? new Set(Object.keys(box.faces).map((side) => box.instances[side] ?? ""))
              : [""];
            for (const instance of groups) {
              const id = preview.data?.materials?.[instance] ?? layer.materials[bone.name] ?? "";
              const face =
                instance && pass === 0
                  ? (overrides.get(instance) ??
                    textureURL(preview.pack, preview.data?.textures?.[instance] ?? instance))
                  : undefined;
              const key = JSON.stringify([l, pass, id, instance]);
              let entry = surfaces.get(key);
              if (!entry) {
                const material = surface(
                  preview,
                  id,
                  face ?? texture ?? (path ? undefined : preview.fallback),
                  unlit || layer.unlit,
                  pass > 0 || l > 0,
                  draw,
                );
                material.wireframe = wire;
                entry = { material, layer: l };
                surfaces.set(key, entry);
              }
              const mesh = new T.Mesh(
                box ? geometry(box, data.size, instance) : polygons(bone.polygons),
                entry.material,
              );
              const priority = ++order;
              mesh.renderOrder = priority;
              mesh.onBeforeRender = () => {
                mesh.material.polygonOffsetUnits = -Math.min(priority, 64) - pass - l;
              };
              node.add(mesh);
            }
          }
        });
      });
    });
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
  function update(frame: Frame) {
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
    for (const entry of surfaces.values()) shade(entry.material, layers[entry.layer], frame);
    return layers;
  }
  return {
    update,
    face(name: string, url?: string) {
      if (url) overrides.set(name, url);
      else overrides.delete(name);
      signature = "";
    },
    clear,
    visibility(names: Set<string>) {
      hidden = names;
    },
    wireframe(value: boolean) {
      wire = value;
      for (const entry of surfaces.values()) entry.material.wireframe = value;
    },
  };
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
  const stage = new T.Group();
  const outline = new T.Box3Helper(new T.Box3(), 0xffb15e);
  const boneBox = new T.Box3Helper(new T.Box3(), 0x41e0d0);
  const boneFrame = new T.Group();
  boneFrame.matrixAutoUpdate = false;
  boneFrame.add(boneBox);
  let inspected = "";
  stage.add(root, equipment, markers, outline, boneFrame);
  scene.add(stage, light, new T.AmbientLight(0xffffff, 1.9));
  let context = "",
    showBounds = false;
  function presentation(data?: Scene) {
    const t = data?.display[context];
    stage.position.fromArray(t?.translation ?? [0, 0, 0]);
    stage.scale.fromArray(t?.scale ?? [1, 1, 1]);
    const [x, y, z] = t?.rotation ?? [0, 0, 0];
    stage.rotation.set(
      T.MathUtils.degToRad(x),
      T.MathUtils.degToRad(y),
      T.MathUtils.degToRad(z),
      "XYZ",
    );
    const b = data?.bounds;
    const w = b?.visible_bounds_width ?? 0,
      h = b?.visible_bounds_height ?? 0;
    outline.visible = showBounds && w > 0 && h > 0;
    if (outline.visible)
      outline.box.setFromCenterAndSize(
        new T.Vector3().fromArray(b?.visible_bounds_offset ?? [0, 0, 0]).multiplyScalar(16),
        new T.Vector3(w, h, w).multiplyScalar(16),
      );
  }
  let disposed = false,
    anchor = "",
    sound = false;
  const draw = () => {
    if (!disposed) renderer.render(scene, camera);
  };
  const base = modelGroup(root, preview, draw);
  let attached: ReturnType<typeof modelGroup> | undefined;
  let grip = 0,
    itemActive = true;
  const axes = new Map<string, T.AxesHelper>();
  const anchors = new Map<string, T.Matrix4>();
  const sounds = new Map<HTMLAudioElement, Preview>();
  let itemPreview: Preview | undefined;
  const itemAnchors = new Map<string, T.Matrix4>();
  const sparks = new Map<
    T.Mesh<T.SphereGeometry, T.MeshBasicMaterial>,
    { end: number; locator?: string; source: Preview }
  >();
  let angle = 0,
    previousTime = 0;
  let latest = initial,
    summary = "";
  markers.visible = false;
  equipment.matrixAutoUpdate = false;

  function position(frame: Frame, layers: Layer[]) {
    boneFrame.visible = false;
    anchors.clear();
    for (const layer of layers) {
      const id = layer.geometry;
      for (const [name, matrix] of Object.entries(frame.locators[id] ?? {}))
        anchors.set(name, new T.Matrix4().fromArray(matrix));
      const data = preview.scenes.find((s) => s.name === id);
      data?.bones.forEach((bone, i) => {
        if (layer === layers[0] && inspected === bone.name && bone.bounds) {
          const b = bone.bounds;
          boneFrame.visible = true;
          boneBox.box.min.set(b.minX, b.minY, b.minZ);
          boneBox.box.max.set(b.maxX, b.maxY, b.maxZ);
          boneFrame.matrix.fromArray(frame.poses[id][i]);
          boneFrame.matrixWorldNeedsUpdate = true;
        }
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
    equipment.visible = itemActive && !!transform && !frame.hideItem;
    if (transform) {
      equipment.matrix
        .copy(transform)
        .multiply(new T.Matrix4().makeRotationZ(angle))
        .scale(new T.Vector3().setScalar(preview.options.heldItemScale))
        .multiply(new T.Matrix4().makeTranslation(0, -grip, 0));
      equipment.matrixWorldNeedsUpdate = true;
    }
  }

  function stopSounds(source?: Preview) {
    for (const [audio, owner] of sounds)
      if (!source || source === owner) {
        audio.pause();
        sounds.delete(audio);
      }
  }

  function effects(
    frame: Frame | null,
    time: number,
    source: Preview,
    points: Map<string, T.Matrix4>,
  ) {
    for (const [mesh, particle] of sparks) {
      if (particle.source !== source) continue;
      if (!frame || time < previousTime || time >= particle.end) {
        stage.remove(mesh);
        mesh.geometry.dispose();
        mesh.material.dispose();
        sparks.delete(mesh);
      } else if (particle.locator) {
        const matrix = points.get(particle.locator);
        if (matrix) mesh.position.setFromMatrixPosition(matrix);
      }
    }
    if (!frame || time < previousTime) stopSounds(source);
    if (!frame) return;
    for (const effect of frame.effects) {
      if (effect.kind === "sound") {
        const name = source.options.soundEffects[effect.id] ?? effect.id;
        const sample = source.pack.samples?.[name];
        const url = source.pack.sounds?.[sample?.[0] ?? name];
        if (sound && url && sounds.size < 16) {
          const audio = new Audio(url);
          if (sample) {
            audio.volume = Math.max(0, Math.min(1, sample[1]));
            audio.preservesPitch = false;
            audio.playbackRate = Math.max(0.25, Math.min(4, sample[2]));
          }
          sounds.set(audio, source);
          audio.onended = () => sounds.delete(audio);
          audio.play().catch(() => sounds.delete(audio));
        }
      } else if (sparks.size < 64) {
        const id =
          source.options.particleEffects[effect.id] ??
          source.options.particleEmitters[effect.id] ??
          effect.id;
        const components = source.pack.particles?.[id] as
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
        const matrix = points.get(effect.locator) ?? points.get("");
        if (matrix) spark.position.setFromMatrixPosition(matrix);
        sparks.set(spark, {
          source,
          end: time + (lifetime > 0 ? Math.min(lifetime, 10) : 0.45),
          locator: effect.attached ? effect.locator : undefined,
        });
        stage.add(spark);
      }
    }
  }

  function update(frame: Frame, time: number) {
    latest = frame;
    const layers = base.update(frame);
    position(frame, layers);
    presentation(preview.scenes.find((s) => s.name === layers[0]?.geometry));
    effects(frame, time, preview, anchors);
    if (time < previousTime && itemPreview) effects(null, time, itemPreview, itemAnchors);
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
    face(name: string, url?: string) {
      base.face(name, url);
      base.update(latest);
      draw();
    },
    inspect(name: string) {
      inspected = name;
      position(latest, base.update(latest));
      draw();
    },
    presentation(key: string, visible: boolean) {
      context = key;
      showBounds = visible;
      presentation(
        preview.follow && latest.layers
          ? preview.scenes.find((s) => s.name === latest.layers?.[0]?.geometry)
          : preview.scenes[0],
      );
      draw();
    },
    summary: () => summary,
    finished: () => latest.finished,
    active: () => (preview.follow ? latest.layers?.[0] : undefined),
    angle(degrees: number) {
      angle = (degrees * Math.PI) / 180;
      position(latest, base.update(latest));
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
    equip(name: string, part?: Preview, offset = 0) {
      if (itemPreview) effects(null, previousTime, itemPreview, itemAnchors);
      itemPreview = part;
      anchor = name;
      grip = offset;
      attached?.clear();
      attached = part
        ? modelGroup(equipment, part, draw, preview.options.heldItemIgnoresLighting)
        : undefined;
      position(latest, base.update(latest));
      draw();
    },
    item(frame: Frame) {
      itemActive = frame.item !== "";
      const layers = attached?.update(frame);
      equipment.visible = itemActive && anchors.has(anchor) && !latest.hideItem;
      if (itemPreview && layers) {
        itemAnchors.clear();
        itemAnchors.set("", equipment.matrix);
        for (const layer of layers)
          for (const [name, local] of Object.entries(frame.locators[layer.geometry] ?? {}))
            itemAnchors.set(
              name,
              new T.Matrix4().multiplyMatrices(equipment.matrix, new T.Matrix4().fromArray(local)),
            );
        effects(equipment.visible ? frame : null, previousTime, itemPreview, itemAnchors);
      }
      draw();
    },
    visibility(names: Set<string>) {
      base.visibility(names);
      base.update(latest);
      draw();
    },
    wireframe(on: boolean) {
      base.wireframe(on);
      attached?.wireframe(on);
      draw();
    },
    dispose() {
      disposed = true;
      observer.disconnect();
      controls.dispose();
      renderer.resetState();
      base.clear();
      attached?.clear();
      for (const marker of axes.values()) marker.dispose();
      for (const mesh of sparks.keys()) {
        mesh.geometry.dispose();
        mesh.material.dispose();
      }
      stopSounds();
      outline.dispose();
      boneBox.dispose();
      grid.dispose();
      renderer.dispose();
    },
  };
}
