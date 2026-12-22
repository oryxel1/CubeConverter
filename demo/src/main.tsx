import { useEffect, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import { RootProvider } from "fumadocs-ui/provider/base";
import { Accordion, Accordions } from "fumadocs-ui/components/accordion";
import { Callout } from "fumadocs-ui/components/callout";
import { Box, Boxes, Download, FileUp, Focus, Pause, Play, BookOpen } from "lucide-react";
import { runtime, run, type Model } from "./runtime";
import { mount, type Scene } from "./scene";
import { Gallery, selectedPack, exampleId } from "./gallery";
import { read, release, type Pack } from "./files";
import { actorFor, flags, inputs, resources } from "./actors";
import "./style.css";

type Display = ReturnType<typeof mount>;
function Picker({
  label,
  items,
  index,
  onChange,
  empty,
}: {
  label: string;
  items: { label: string }[];
  index: number;
  onChange: (i: number) => void;
  empty?: string;
}) {
  return (
    <label>
      {label}
      <select
        aria-label={label}
        title={items[index]?.label}
        value={index}
        onChange={(e) => onChange(Number(e.target.value))}
      >
        {empty && <option value={-1}>{empty}</option>}
        {items.map((item, i) => (
          <option key={i} value={i}>
            {item.label}
          </option>
        ))}
      </select>
    </label>
  );
}

function describeError(error: unknown) {
  try {
    return String(error);
  } catch {
    return "The Java runtime failed. Reload the page and try again.";
  }
}

function App() {
  const [pack, setPack] = useState<Pack>(selectedPack);
  const [model, setModel] = useState(0);
  const [texture, setTexture] = useState(0);
  const [clip, setClip] = useState(() => (actorFor(pack, 0) ? pack.clips.length : 0));
  const actor = actorFor(pack, model);
  const automatic = !!actor && clip === pack.clips.length;
  const [values, setValues] = useState<Record<string, number>>({});
  const [state, setState] = useState("");
  const input = (t: number) =>
    inputs(t, { ...values, ground_speed: speed }, automatic ? actor : undefined);
  const [session, setSession] = useState<{
    java: Model;
    scene: Scene;
    display: Display;
    duration: number;
    sampled: { time: number; inputs: string };
  }>();
  const [error, setError] = useState("");
  const [status, setStatus] = useState("Starting Java 25…");
  const [playing, play] = useState(!matchMedia("(prefers-reduced-motion: reduce)").matches);
  const [wire, setWire] = useState(false);
  const [hidden, hide] = useState(new Set<string>());
  const [speed, setSpeed] = useState(1);
  const [pattern, setPattern] = useState("*");
  const [matches, setMatches] = useState<string[]>([]);
  const [expression, setExpression] = useState("math.sin(q.anim_time * 90)");
  const [result, setResult] = useState("");
  const canvas = useRef<HTMLCanvasElement>(null);
  const timeline = useRef<HTMLInputElement>(null);
  const clock = useRef<HTMLOutputElement>(null);
  const time = useRef(0);
  const duration = session?.duration ?? 0;

  function changeModel(pack: Pack, index: number) {
    const id = pack.models[index].label.split(".").pop()!.toLowerCase();
    const texture = pack.textures.findIndex(
      (t) =>
        t.label.toLowerCase().split("/").pop() === id + ".png" ||
        (id.startsWith("woc_bow_") && t.label.endsWith(id.slice(4) + ".png")),
    );
    const clip = pack.clips.findIndex((c) =>
      c.label.toLowerCase().split(".").includes(id.split("_")[0]),
    );
    setModel(index);
    setTexture(texture < 0 && (exampleId(pack) || pack.textures.length === 1) ? 0 : texture);
    setValues({});
    setClip(
      actorFor(pack, index)
        ? pack.clips.length
        : exampleId(pack) || (clip < 0 && pack.clips.length === 1)
          ? 0
          : clip,
    );
    hide(new Set());
    setPattern("*");
  }
  function open(next: Pack, push = true) {
    if (push) {
      const url = new URL(location.href);
      const id = exampleId(next);
      if (id) url.searchParams.set("example", id);
      else url.searchParams.delete("example");
      url.hash = "";
      history.pushState(null, "", url);
    }
    setPack(next);
    changeModel(next, 0);
  }
  useEffect(() => {
    const back = () => open(selectedPack(), false);
    window.addEventListener("popstate", back);
    return () => window.removeEventListener("popstate", back);
  }, []);
  async function load(files: FileList) {
    try {
      open(await read(files));
    } catch (e) {
      setError(describeError(e));
    }
  }
  useEffect(() => () => release(pack), [pack]);
  useEffect(() => {
    let disposed = false;
    let display: Display | undefined;
    setSession(undefined);
    setMatches([]);
    setError("");
    setResult("");
    async function start() {
      const Viewer = await runtime;
      if (disposed) return;
      setStatus("Reading geometry…");
      const entry = pack.models[model];
      const java = await run(() => new Viewer(entry.doc, entry.index));
      if (disposed) return;
      if (entry.doc.includes("texture_meshes") && pack.textures[texture]) {
        const img = new Image();
        img.src = pack.textures[texture].url;
        await img.decode();
        const { width, height } = img;
        if (width > 512 || height > 512)
          throw Error("Texture meshes support images up to 512 × 512.");
        const ctx = new OffscreenCanvas(width, height).getContext("2d")!;
        ctx.drawImage(img, 0, 0);
        const pixels = ctx.getImageData(0, 0, width, height).data;
        let mask = "";
        for (let i = 3; i < pixels.length; i += 4) mask += pixels[i] ? "1" : "0";
        await run(() => java.texture(width, height, mask));
      }
      const scene: Scene = JSON.parse(await run(() => java.scene()));
      if (!scene.bones.some((b) => b.boxes.length)) throw Error("No visible cubes in this model.");
      if (disposed) return;
      if (automatic) {
        setStatus("Resolving animations…");
        const graph = await resources(pack, actor);
        if (disposed) return;
        await run(() => java.actor(graph));
      }
      const duration = automatic ? 10 : await run(() => java.animate(pack.clips[clip]?.body ?? ""));
      if (disposed) return;
      const sampled = { time: 0, inputs: input(0) };
      const pose = JSON.parse(await run(() => java.frame(0, speed, sampled.inputs)));
      const initialState = automatic ? await run(() => java.status()) : "";
      if (disposed) return;
      display = mount(canvas.current!, scene, pack.textures[texture]?.url, pose);
      time.current = 0;
      setState(initialState);
      setSession({ java, scene, display, duration, sampled });
      setStatus("");
    }
    start().catch((e) => {
      if (!disposed) {
        setStatus("");
        setError(describeError(e));
      }
    });
    return () => {
      disposed = true;
      display?.dispose();
    };
  }, [pack, model, texture, clip]);
  useEffect(() => session?.display.visibility(hidden), [session, hidden]);
  useEffect(() => session?.display.wireframe(wire), [session, wire]);
  useEffect(() => {
    let active = true;
    if (session)
      run(() => session.java.select(pattern))
        .then((names) => {
          if (active) setMatches(JSON.parse(names));
        })
        .catch((e) => setError(describeError(e)));
    return () => {
      active = false;
    };
  }, [session, pattern]);
  useEffect(() => {
    if (!session) return;

    let active = true,
      frame = 0,
      last = performance.now(),
      previous = -1;
    async function tick() {
      const now = performance.now();
      if (playing && duration) {
        time.current += (now - last) / 1000;
        if (!automatic) time.current %= duration;
      }
      last = now;
      if (previous !== time.current) {
        previous = time.current;
        const inputs = input(previous);
        // Pausing, resuming or mounting the canvas must not advance a controller twice.
        if (previous !== session!.sampled.time || inputs !== session!.sampled.inputs) {
          const [pose, status] = await run(async () => [
            await session!.java.frame(previous, speed, inputs),
            automatic ? await session!.java.status() : "",
          ]);
          if (!active) return;
          session!.sampled = { time: previous, inputs };
          session!.display.update(JSON.parse(pose));
          setState(status);
        }
        const shown = automatic && previous > duration ? previous % duration : previous;
        timeline.current!.value = String(shown);
        clock.current!.value = shown.toFixed(2) + " / " + duration.toFixed(2) + " s";
      }
      frame = requestAnimationFrame(() => tick().catch(fail));
    }
    function fail(e: unknown) {
      if (active) setError(describeError(e));
    }
    tick().catch(fail);
    return () => {
      active = false;
      cancelAnimationFrame(frame);
    };
  }, [session, playing, duration, speed, values, automatic]);
  async function download() {
    if (!session) return;
    try {
      const a = document.createElement("a");
      a.href = URL.createObjectURL(
        new Blob([await run(() => session.java.exportItem())], { type: "application/json" }),
      );
      a.download = "item.json";
      a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 1000);
    } catch (e) {
      setError(describeError(e));
    }
  }
  return (
    <>
      <header>
        <strong>
          <Box /> CubeConverter
        </strong>
        <a href="#guide">
          <BookOpen />
          Guide
        </a>
        <a href="https://github.com/AlexProgrammerDE/CubeConverter">GitHub ↗</a>
      </header>
      <main>
        <div className="title">
          <h1>Model studio</h1>
          <label className="primary">
            <FileUp />
            Open files
            <input
              className="sr-only"
              type="file"
              multiple
              accept=".json,.png,.zip,.mcpack"
              onChange={async (e) => {
                const input = e.currentTarget;
                if (input.files?.length) await load(input.files);
                input.value = "";
              }}
            />
          </label>
          <button disabled={!session} onClick={download}>
            <Download />
            Export Java
          </button>
        </div>
        <Gallery pack={pack} open={open} />
        {error && (
          <div role="alert">
            {error} <button onClick={() => setError("")}>Dismiss</button>
          </div>
        )}
        <div
          className="studio"
          onDragOver={(e) => e.preventDefault()}
          onDrop={(e) => {
            e.preventDefault();
            void load(e.dataTransfer.files);
          }}
        >
          <section>
            <div className="viewport">
              <canvas
                key={JSON.stringify([pack.models[model].label, model, texture, clip])}
                ref={canvas}
                aria-label="Interactive model"
              />
              <div className="tools">
                <button title="Wireframe" aria-pressed={wire} onClick={() => setWire(!wire)}>
                  <Boxes />
                </button>
                <button title="Reset camera" onClick={() => session?.display.reset()}>
                  <Focus />
                </button>
              </div>
              {status && <span role="status">{status}</span>}
              {session && (
                <small>
                  {session.scene.name} · {session.scene.bones.length} bones ·{" "}
                  {session.scene.bones.reduce((n, b) => n + b.boxes.length, 0)} cubes
                </small>
              )}
            </div>
            <div className="time">
              <button
                aria-label={playing ? "Pause" : "Play"}
                disabled={!duration}
                onClick={() => play(!playing)}
              >
                {playing ? <Pause /> : <Play />}
              </button>
              <input
                ref={timeline}
                aria-label="Time"
                type="range"
                min="0"
                max={duration}
                step=".001"
                disabled={!duration}
                defaultValue="0"
                onInput={(e) => {
                  play(false);
                  time.current = Number(e.currentTarget.value);
                }}
              />
              <output ref={clock} aria-live="off" />
            </div>
          </section>
          <aside>
            <Picker
              label="Geometry"
              items={pack.models}
              index={model}
              onChange={(i) => changeModel(pack, i)}
            />
            <Picker
              label="Texture"
              items={pack.textures}
              index={texture}
              onChange={setTexture}
              empty="Untextured"
            />
            <Picker
              label="Animation"
              items={actor ? [...pack.clips, { label: "Entity playback" }] : pack.clips}
              index={clip}
              onChange={setClip}
              empty="Bind pose"
            />
            {automatic && (
              <div className="controller-state" aria-label="Controller state">
                {state || "Entity scripts"}
              </div>
            )}
            <Accordions defaultValue={["bones"]}>
              {automatic && (
                <Accordion title="Actor inputs" value="inputs">
                  <label>
                    Ground speed · {speed}
                    <input
                      aria-label="Ground speed"
                      type="range"
                      min="0"
                      max="4"
                      step=".1"
                      value={speed}
                      onChange={(e) => setSpeed(+e.target.value)}
                    />
                  </label>
                  <div className="bones actor-flags">
                    {Object.entries({ ...flags, is_using_item: "Using item" }).map(
                      ([key, label]) => (
                        <label key={key}>
                          <input
                            type="checkbox"
                            checked={Boolean(
                              values[key] ??
                              (key === "is_using_item" && actor?.["minecraft:attachable"]),
                            )}
                            onChange={(e) =>
                              setValues({ ...values, [key]: Number(e.target.checked) })
                            }
                          />
                          {label}
                        </label>
                      ),
                    )}
                  </div>
                  {(
                    [
                      ["target_x_rotation", "Look pitch", -90, 90],
                      ["target_y_rotation", "Look yaw", -180, 180],
                      ["wing_flap_speed", "Wing flap speed", 0, 30],
                      ["flap_rate", "Wing phase rate", 0, 12],
                    ] as const
                  ).map(([key, label, min, max]) => (
                    <label key={key}>
                      {label} · {values[key] ?? 0}
                      <input
                        aria-label={label}
                        type="range"
                        min={min}
                        max={max}
                        value={values[key] ?? 0}
                        onChange={(e) => setValues({ ...values, [key]: +e.target.value })}
                      />
                    </label>
                  ))}
                </Accordion>
              )}
              <Accordion title="Bones" value="bones">
                <input
                  aria-label="Bone pattern"
                  value={pattern}
                  onChange={(e) => setPattern(e.target.value)}
                />
                <div className="bones">
                  {matches.map((name) => (
                    <label key={name}>
                      <input
                        type="checkbox"
                        checked={!hidden.has(name)}
                        onChange={() => {
                          const next = new Set(hidden);
                          if (!next.delete(name)) next.add(name);
                          hide(next);
                        }}
                      />
                      {name}
                    </label>
                  ))}
                </div>
              </Accordion>
              <Accordion title="MoLang" value="molang">
                <label>
                  q.ground_speed · {speed}
                  <input
                    type="range"
                    min="0"
                    max="4"
                    step=".1"
                    value={speed}
                    onChange={(e) => setSpeed(Number(e.target.value))}
                  />
                </label>
                <input
                  aria-label="Expression"
                  value={expression}
                  onChange={(e) => setExpression(e.target.value)}
                />
                <button
                  disabled={!session}
                  onClick={async () => {
                    try {
                      setResult(
                        String(await run(() => session!.java.evaluate(expression, time.current))),
                      );
                    } catch (e) {
                      setResult(describeError(e));
                    }
                  }}
                >
                  Evaluate
                </button>{" "}
                <output>{result}</output>
              </Accordion>
            </Accordions>
          </aside>
        </div>
        <article id="guide" className="prose">
          <h2>Using the studio</h2>
          <p>
            Drop a Bedrock geometry JSON, PNG and animation JSON together, or open a ZIP or .mcpack.
            Use trusted files only. Choose a geometry, then check the texture and clip. The studio
            suggests matches by name.
          </p>
          <p>
            Drag to orbit, scroll to zoom and right-drag to pan. Scrub to pause. Filter bones with a
            wildcard such as <code>*arm*</code>. Try <code>q.anim_time</code> in MoLang or change
            ground speed to adjust Pip’s hover. Choose Entity playback to run the pack’s scripts and
            controllers. Change movement and pose in Actor inputs. Select a clip to inspect it on
            its own.
          </p>
          <Callout title="Local preview">
            Files stay in this tab. The studio loads CheerpJ from its CDN. The viewer loads
            supported vanilla animation dependencies from Mojang’s bedrock-samples repository. Pack
            files override them. The viewer simulates game inputs and renders one texture without
            particles, sound or material passes. Sample downloads include credits and selected
            assets. They do not add spawnable entities.
          </Callout>
          <p>
            Export Java converts the original bind pose to a Java item model for 1.21.11+. Supply
            your own texture at <code>textures/item/preview.png</code>. Playback and hidden bones
            only affect the preview.
          </p>
        </article>
      </main>
    </>
  );
}
createRoot(document.getElementById("root")!).render(
  <RootProvider theme={{ defaultTheme: "dark", enabled: false }} search={{ enabled: false }}>
    <App />
  </RootProvider>,
);
