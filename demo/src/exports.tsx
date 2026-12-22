import { useState } from "react";
import { strToU8, zipSync } from "fflate";
import { run, type Model } from "./runtime";

export const defaults = {
  rotation: "POST_1_21_11",
  fitting: "default",
  horizontal: 24,
  below: 16,
  above: 32,
};
type Settings = typeof defaults;
type Source = { bone: string; cube: number; materials: Record<string, string> };

export async function downloadModel(
  java: Model,
  name: string,
  kind: "item" | "block" | "parts",
  settings: Settings,
) {
  const link = document.createElement("a");
  let blob: Blob;
  if (kind === "parts") {
    const parts: { model: unknown; transform: unknown }[] = JSON.parse(
      await run(() => java.exportParts(name)),
    );
    const files: Record<string, Uint8Array> = {};
    const manifest = parts.map(({ model, transform }, i) => {
      const file = `part_${i}.json`;
      files[file] = strToU8(JSON.stringify(model));
      return { file, transform };
    });
    files["transforms.json"] = strToU8(JSON.stringify(manifest, null, 2));
    blob = new Blob([zipSync(files, { level: 0 }).slice()], { type: "application/zip" });
    link.download = "items.zip";
  } else {
    const { rotation, fitting, ...limits } = settings;
    const text = await run(() =>
      kind === "block"
        ? java.exportBlock(name)
        : java.exportItem(name, rotation, fitting === "custom" ? JSON.stringify(limits) : fitting),
    );
    blob = new Blob([text], { type: "application/json" });
    link.download = kind + ".json";
  }
  link.href = URL.createObjectURL(blob);
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
}

export function ExportControls({
  java,
  name,
  settings,
  onChange,
  onDownload,
  onError,
}: {
  java: Model;
  name: string;
  settings: Settings;
  onChange: (s: Settings) => void;
  onDownload: () => void;
  onError: (e: unknown) => void;
}) {
  const [sources, setSources] = useState<Source[]>();
  const [index, setIndex] = useState(0);
  const source = sources?.[index];
  return (
    <>
      <label>
        Item rotation format
        <select
          value={settings.rotation}
          onChange={(e) => onChange({ ...settings, rotation: e.target.value })}
        >
          <option value="POST_1_21_11">1.21.11+</option>
          <option value="POST_1_21_6">1.21.6–1.21.10</option>
          <option value="HACKY_POST_1_21_6">1.21.6–1.21.10 (adjust axes)</option>
          <option value="PRE_1_21_6">Before 1.21.6</option>
          <option value="HACKY_PRE_1_21_6">Before 1.21.6 (adjust axes)</option>
        </select>
      </label>
      <label>
        Item fitting
        <select
          value={settings.fitting}
          onChange={(e) => onChange({ ...settings, fitting: e.target.value })}
        >
          <option value="default">Java item limits</option>
          <option value="unbounded">Original scale</option>
          <option value="custom">Custom limits</option>
        </select>
      </label>
      {settings.fitting === "custom" &&
        (["horizontal", "below", "above"] as const).map((key) => (
          <label key={key}>
            Limit {key} (px)
            <input
              type="number"
              min="0.01"
              step="any"
              value={settings[key] || ""}
              onChange={(e) => onChange({ ...settings, [key]: Number(e.target.value) })}
            />
          </label>
        ))}
      <button onClick={onDownload}>Export separate items</button>
      <button
        onClick={() =>
          run(() => java.blockSources(name))
            .then((s) => setSources(JSON.parse(s)))
            .catch(onError)
        }
      >
        Inspect block elements
      </button>
      {sources?.length === 0 && <output>No block elements</output>}
      {source && (
        <>
          <label>
            Block element
            <select value={index} onChange={(e) => setIndex(Number(e.target.value))}>
              {sources!.map((s, i) => (
                <option value={i} key={i}>
                  {i} · {s.bone}
                </option>
              ))}
            </select>
          </label>
          <output aria-label="Element source">
            {source.bone} · cube {source.cube}
            {Object.entries(source.materials).map(([side, id]) => (
              <div key={side}>
                {side.toLowerCase()} · {id}
              </div>
            ))}
          </output>
        </>
      )}
    </>
  );
}
