import mit from "../../LICENSE?raw";
import { strToU8, zipSync } from "fflate";
import { colors, gallery as originals } from "./example";
import { samples } from "./samples";
import { useState, useEffect } from "react";
type ExampleId = keyof typeof samples | keyof typeof originals;
const gallery = {
  ...originals,
  ...Object.fromEntries(Object.entries(samples).map(([id, s]) => [id, s.pack])),
} as Record<ExampleId, Pack>;
function imported(id: ExampleId) {
  return id in samples ? samples[id as keyof typeof samples] : undefined;
}
import type { Pack } from "./files";

const ids = Object.keys(gallery) as ExampleId[];
export function selectedPack() {
  const id = new URL(location.href).searchParams.get("example");
  return gallery[ids.find((key) => key === id) ?? "frost_moose"];
}
export function exampleId(pack: Pack) {
  return ids.find((id) => gallery[id] === pack);
}

// Draw the front elevation from the same cubes as the interactive preview.
function icon(id: ExampleId) {
  if (imported(id)) return <img alt="" src={`/models/${id}.webp`} />;
  const model = JSON.parse(gallery[id].models[0].doc)["minecraft:geometry"][0];
  type Cube = { origin: number[]; size: number[]; uv: { north: { uv: number[] } } };
  const boxes: Cube[] = model.bones.flatMap((b: { cubes: Cube[] }) => b.cubes);
  const min = (axis: number) => Math.min(...boxes.map((b) => b.origin[axis]));
  const max = (axis: number) => Math.max(...boxes.map((b) => b.origin[axis] + b.size[axis]));
  return (
    <svg aria-hidden viewBox={[min(0), -max(1), max(0) - min(0), max(1) - min(1)].join(" ")}>
      {boxes
        .sort((a, b) => b.origin[2] - a.origin[2])
        .map(({ origin: [x, y], size: [w, h], uv }, i) => (
          <rect key={i} x={x} y={-y - h} width={w} height={h} fill={colors[uv.north.uv[0]]} />
        ))}
    </svg>
  );
}

export function galleryFile(id: ExampleId) {
  const pack = gallery[id];
  const json = (data: unknown) => strToU8(JSON.stringify(data, null, 2));
  const version = [1, 0, 0];
  const source = imported(id);
  const manifest = json({
    format_version: 2,
    header: {
      name: pack.models[0].label,
      description: "CubeConverter model example",
      uuid: crypto.randomUUID(),
      version,
      min_engine_version: [1, 20, 0],
    },
    modules: [{ type: "resources", uuid: crypto.randomUUID(), version }],
  });
  const files = zipSync(
    source
      ? { ...source.files, "manifest.json": manifest }
      : {
          "manifest.json": manifest,
          [`models/entity/${id}.geo.json`]: json(JSON.parse(pack.models[0].doc)),
          [`animations/${id}.animation.json`]: json({
            format_version: "1.8.0",
            animations: { ["animation." + id + ".demo"]: JSON.parse(pack.clips[0].body) },
          }),
          [`textures/entity/${id}.png`]: Uint8Array.from(
            atob(pack.textures[0].url.split(",")[1]),
            (c) => c.charCodeAt(0),
          ),
          [`entity/${id}.entity.json`]: json({
            format_version: "1.10.0",
            "minecraft:client_entity": {
              description: {
                identifier: "cubeconverter:" + id,
                materials: { default: "entity_alphatest" },
                textures: { default: "textures/entity/" + id },
                geometry: { default: "geometry." + id },
                animations: { demo: "animation." + id + ".demo" },
                scripts: { animate: ["demo"] },
                render_controllers: ["controller.render.default"],
              },
            },
          }),
          "LICENSE.txt": strToU8(mit),
          "CREDITS.txt": strToU8(
            "CubeConverter contributors · MIT\nhttps://github.com/AlexProgrammerDE/CubeConverter/tree/main/demo",
          ),
        },
  );
  return new File([files.slice()], id + ".mcpack", { type: "application/zip" });
}
function downloadPack(id: ExampleId) {
  const a = document.createElement("a");
  a.href = URL.createObjectURL(galleryFile(id));
  a.download = id + ".mcpack";
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}

export function Gallery({ pack, open }: { pack: Pack; open: (pack: Pack) => void }) {
  const current = exampleId(pack);
  const source = current && imported(current);
  const category = current === "bow" ? "Community" : source ? "Official samples" : "Examples";
  const [group, setGroup] = useState(category);
  useEffect(() => setGroup(category), [category]);
  return (
    <>
      <div className="groups">
        {["Official samples", "Community", "Examples"].map((label) => (
          <button key={label} aria-pressed={group === label} onClick={() => setGroup(label)}>
            {label}
          </button>
        ))}
      </div>
      <nav aria-label="Example models" className="gallery">
        {ids
          .filter(
            (id) =>
              (id === "bow" ? "Community" : imported(id) ? "Official samples" : "Examples") ===
              group,
          )
          .map((id) => (
            <a
              key={id}
              href={"?example=" + id}
              aria-current={current === id ? "page" : undefined}
              onClick={(e) => {
                if (e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) return;
                e.preventDefault();
                if (id !== current) open(gallery[id]);
              }}
            >
              {icon(id)}
              {imported(id)?.name ?? gallery[id].models[0].label}
            </a>
          ))}
      </nav>
      {current && (
        <div className="credits">
          <span>
            {source ? (
              <>
                <a href={source.source}>{source.author}</a> · {source.license}
              </>
            ) : (
              <>
                CubeConverter contributors ·{" "}
                <a href="https://github.com/AlexProgrammerDE/CubeConverter/blob/main/LICENSE">
                  MIT
                </a>
              </>
            )}
          </span>
          <a
            download={current + ".geo.json"}
            href={
              "data:application/json;charset=utf-8," +
              encodeURIComponent(JSON.stringify(JSON.parse(pack.models[0].doc), null, 2))
            }
          >
            Bedrock JSON
          </a>
          <button onClick={() => downloadPack(current)}>Download .mcpack</button>
        </div>
      )}
    </>
  );
}
