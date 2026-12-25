import { lazy, Suspense, useEffect, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import { RootProvider } from "fumadocs-ui/provider/base";
import { Accordion, Accordions } from "fumadocs-ui/components/accordion";
import { Callout } from "fumadocs-ui/components/callout";
import { Box, Boxes, Download, FileUp, Focus, Pause, Play, BookOpen } from "lucide-react";
import type { Model } from "./runtime";
import { mount, type Frame, type Scene } from "./scene";
import { Gallery, selectedPack, exampleId } from "./gallery";
import { read, release, type Pack } from "./files";
import { actorFor, flags, inputs as actorInputs } from "./actors";
import { type Preview, prepare, pairedTexture } from "./preview";
import { textureURL } from "./textures";
import { gallery } from "./example";
import { defaults, downloadModel, ExportControls } from "./exports";
import "./style.css";

import { pages, type Page } from "./pages";
import "./studio.css";
const Workspace = lazy(() => import("./workspace"));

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
    return "The model viewer failed. Reload the page and try again.";
  }
}

function sameInputs(a: Record<string, number>, b: Record<string, number>) {
  const keys = Object.keys(a);
  return keys.length === Object.keys(b).length && keys.every((key) => a[key] === b[key]);
}

function effectLabel(frame: Frame) {
  return frame.effects.map((e) => [e.kind, e.id, e.locator].filter(Boolean).join(" · ")).join(", ");
}

function App() {
  const [page, setPage] = useState<Page>("Models");
  const [pack, setPack] = useState<Pack>(selectedPack);
  const [model, setModel] = useState(0);
  const [texture, setTexture] = useState(0);
  const [clip, setClip] = useState(() => (actorFor(pack, 0) ? pack.clips.length : 0));
  const actor = actorFor(pack, model);
  const automatic = !!actor && clip === pack.clips.length;
  const [values, setValues] = useState<Record<string, number>>({});
  const [follow, setFollow] = useState(true);
  const [settings, setSettings] = useState(defaults);
  const [inspected, inspect] = useState("");
  const imported = pack.javaModels?.has(pack.models[model]?.label);
  const modelCode = imported
    ? "var model = JavaItemModel.fromJson(document);"
    : "var models = BedrockGeometryModel.fromJson(json);\nvar model = models.get(" +
      (pack.models[model]?.index ?? 0) +
      ');\nvar item = model.toJavaItemModel(\n    "item/preview", ItemExportOptions.MODERN);';
  const [context, setContext] = useState("");
  const [bounds, setBounds] = useState(false);
  const [faces, setFaces] = useState<Record<string, number>>({});
  const [markers, setMarkers] = useState(false);
  const [sound, setSound] = useState(false);
  const [anchor, setAnchor] = useState("");
  const [manual, setManual] = useState(false);
  const [slot, setSlot] = useState("slot.weapon.mainhand");
  const [binding, setBinding] = useState("");
  const [bound, setBound] = useState("");
  const [composition, setComposition] = useState<{ index: number; parent: string }[]>();
  const [equipment, equip] = useState(-1);
  const [layer, setLayer] = useState("");
  const [angle, setAngle] = useState(0);
  const [event, setEvent] = useState("");
  const [state, setState] = useState("");
  const firstPerson = /^first_?person/i.test(context);
  const input = (t: number) =>
    actorInputs(
      t,
      { ...values, ground_speed: speed, "c.is_first_person": Number(firstPerson) },
      automatic ? actor : undefined,
    );
  const [session, setSession] = useState<{
    java: Model;
    preview: Preview;
    setup?: string;
    item?: { part: Preview; actor: ReturnType<typeof actorFor> };
    scenes: Scene[];
    display: Display;
    duration: number;
    sampled: { time: number; inputs: Record<string, number> };
  }>();
  const [error, setError] = useState("");
  const [status, setStatus] = useState("Loading model…");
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
  const pending = useRef<{ files: FileList | File[]; selected?: string[] } | null>(null);
  const duration = session?.duration || (equipment > 0 && !composition ? 10 : 0);

  const visible = session?.display.active();
  const shownModel = visible ? pack.models.findIndex((m) => m.label === visible.geometry) : -1;
  const shownTexture = visible?.textures[0]
    ? pack.textures.findIndex((t) => t.url === textureURL(pack, visible.textures[0]))
    : -1;
  const current = session?.scenes.find((s) => s.name === visible?.geometry) ?? session?.scenes[0];

  const measured = current?.bones.find((b) => b.name === inspected)?.bounds;
  function changeModel(pack: Pack, index: number) {
    const id = pack.models[index].label.split(".").pop()!.toLowerCase();
    const paired = pairedTexture(pack, index);
    const texture =
      paired >= 0
        ? paired
        : pack.textures.findIndex(
            (t) =>
              t.label
                .toLowerCase()
                .split("/")
                .pop()!
                .replace(/\.(png|jpe?g|tga)$/, "") === id,
          );
    setContext("");
    inspect("");
    setFaces({});
    setManual(false);
    setComposition(undefined);
    setBound("");
    setSlot("slot.weapon.mainhand");
    setAnchor("");
    equip(-1);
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
  function open(next: Pack, push = true, target?: Page) {
    pending.current = null;
    if (push) {
      const url = new URL(location.href);
      const id = exampleId(next);
      if (id) url.searchParams.set("example", id);
      else url.searchParams.delete("example");
      url.hash = "";
      history.pushState(null, "", url);
    }
    setFollow(true);
    setSession(undefined);
    setPack(next);
    setPage(target ?? (next.models.length ? "Models" : "Packs"));
    if (next.models.length) changeModel(next, 0);
  }
  useEffect(() => {
    const back = () => open(selectedPack(), false);
    window.addEventListener("popstate", back);
    return () => window.removeEventListener("popstate", back);
  }, []);
  async function load(files: FileList | File[], selected?: string[], target?: Page) {
    const request = { files, selected };
    pending.current = request;
    try {
      const result = await read(Array.from(files), selected);
      if (pending.current !== request) return release(result);
      open(result, !target, target);
    } catch (e) {
      if (pending.current !== request) return;
      pending.current = null;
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
    if (page !== "Models" || !pack.models.length) return;
    async function start() {
      setStatus(automatic ? "Resolving actor resources…" : "Reading geometry…");
      const preview = await prepare(pack, model, texture, automatic, follow, manual, composition);
      if (disposed) return;
      const { java, scenes } = preview;
      const duration = automatic ? 10 : java.animate(pack.clips[clip]?.body ?? "");
      const sampled = { time: 0, inputs: input(0) };
      const pose = java.sample(0, speed, sampled.inputs);
      display = mount(canvas.current!, preview, pose);
      time.current = 0;
      setState(pose.state);
      setLayer(display.summary());
      setEvent(effectLabel(pose));
      setSession({ preview, java, scenes, display, duration, sampled });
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
  }, [page, pack, model, texture, clip, follow, manual, composition]);
  useEffect(() => session?.display.presentation(context, bounds), [session, context, bounds]);
  useEffect(() => {
    for (const [id, index] of Object.entries(faces))
      session?.display.face(id, pack.textures[index]?.url);
  }, [session, faces, pack]);
  useEffect(() => session?.display.inspect(inspected), [session, inspected]);
  useEffect(() => session?.display.markers(markers), [session, markers]);
  useEffect(() => session?.display.angle(angle), [session, angle]);
  useEffect(() => session?.display.sound(sound), [session, sound]);
  useEffect(() => {
    if (!session || page !== "Models") return;
    let active = true;
    const owner = session;
    owner.item = undefined;
    setBinding("");
    setBound("");
    owner.display.equip(anchor || owner.display.anchors()[0]);
    function setup(scripts: string) {
      if ((owner.setup ?? "[]") === scripts) return;
      owner.setup = scripts;
      owner.java.equip(scripts);
      const pose = owner.java.sample(owner.sampled.time, speed, owner.sampled.inputs);
      owner.display.update(pose, owner.sampled.time);
      setLayer(owner.display.summary());
      setState(pose.state);
      setEvent(effectLabel(pose));
    }
    async function attach() {
      if (
        equipment < 0 ||
        composition ||
        (slot === "slot.armor.head" && owner.preview.options.hideArmor)
      )
        return setup("[]");
      const source = equipment === 0 ? gallery.sword : pack;
      const index = equipment === 0 ? 0 : equipment - 1;
      const itemActor = actorFor(source, index);
      const part = await prepare(
        source,
        index,
        Math.max(0, pairedTexture(source, index)),
        !!itemActor,
        true,
      );
      if (!active) return;
      const bone = part.java.itemBone(slot, firstPerson);
      const anchors = owner.display.anchors();
      const resolved =
        bone && anchors.find((a) => a.toLowerCase() === ("Bone · " + bone).toLowerCase());
      const target = anchor || resolved || anchors[0];
      if (!target) return setup("[]");
      setup(part.java.setup());
      const time = owner.sampled.time;
      const frame = part.java.sample(
        time,
        speed,
        actorInputs(
          time,
          { ...values, ground_speed: speed, "c.is_first_person": Number(firstPerson) },
          itemActor,
        ),
      );
      setBound(target);
      setBinding(frame.item ?? "");
      owner.item = { part, actor: itemActor };
      owner.display.equip(target, part, equipment === 0 ? 4 : 0);
      owner.display.item(frame);
      if (frame.effects.length) setEvent(effectLabel(frame));
    }
    attach().catch((e) => {
      if (active) setError(describeError(e));
    });
    return () => {
      active = false;
    };
  }, [page, session, anchor, equipment, pack, slot, composition, firstPerson]);
  useEffect(() => session?.display.visibility(hidden), [session, hidden]);
  useEffect(() => session?.display.wireframe(wire), [session, wire]);
  useEffect(() => {
    if (!session || !current) return;
    try {
      setMatches(JSON.parse(session.java.select(current.name, pattern)));
    } catch (e) {
      setError(describeError(e));
    }
  }, [session, pattern, current]);
  useEffect(() => {
    if (!session || page !== "Models") return;

    let frame = 0,
      last = performance.now(),
      previous = -1;
    function tick() {
      try {
        update();
      } catch (e) {
        setError(describeError(e));
      }
    }
    function update() {
      const now = performance.now();
      if (playing && duration) {
        time.current += (now - last) / 1000;
      }
      last = now;
      if (previous !== time.current) {
        previous = time.current;
        const inputs = input(previous);
        // Pausing, resuming or mounting the canvas must not advance a controller twice.
        if (previous !== session!.sampled.time || !sameInputs(inputs, session!.sampled.inputs)) {
          const pose = session!.java.sample(previous, speed, inputs);
          session!.sampled = { time: previous, inputs };
          session!.display.update(pose, previous);
          const events = [effectLabel(pose)];
          const item = session!.item;
          if (item) {
            const frame = item.part.java.sample(
              previous,
              speed,
              actorInputs(
                previous,
                { ...values, ground_speed: speed, "c.is_first_person": Number(firstPerson) },
                item.actor,
              ),
            );
            session!.display.item(frame);
            events.push(effectLabel(frame));
            setBinding(frame.item ?? "");
          }
          if (pose.finished && playing) play(false);
          setState(pose.state);
          setLayer(session!.display.summary());
          if (events.some(Boolean)) setEvent(events.filter(Boolean).join(", "));
        }
        const shown = session!.display.finished()
          ? duration
          : previous > duration && duration
            ? previous % duration
            : previous;
        timeline.current!.value = String(shown);
        clock.current!.value = shown.toFixed(2) + " / " + duration.toFixed(2) + " s";
      }
      frame = requestAnimationFrame(tick);
    }
    tick();
    return () => {
      cancelAnimationFrame(frame);
    };
  }, [page, session, playing, duration, speed, values, automatic, firstPerson]);
  const instances = [
    ...new Set(
      current?.bones.flatMap((b) => b.boxes.flatMap((box) => Object.values(box.instances))) ?? [],
    ),
  ];
  function download(kind: "item" | "block" | "parts" = "item") {
    if (!session || !current) return;
    try {
      downloadModel(session.java, current.name, kind, settings);
    } catch (e) {
      setError(describeError(e));
    }
  }
  function renderWorkspace() {
    if (page === "Models") {
      if (!pack.models.length)
        return <p>No drawable models in this stack. Open geometry or choose a gallery model.</p>;
      return (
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
              {current && (
                <small>
                  {current.name} · {current.bones.length} bones ·{" "}
                  {current.bones.reduce((n, b) => n + b.boxes.length, 0)} cubes
                  {current.bones.some((b) => b.polygons.length) &&
                    " · " + current.bones.reduce((n, b) => n + b.polygons.length, 0) + " polygons"}
                </small>
              )}
            </div>
            <div className="time">
              <button
                aria-label={playing ? "Pause" : "Play"}
                disabled={!duration}
                onClick={() => {
                  if (!playing && session?.display.finished()) time.current = 0;
                  play(!playing);
                }}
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
            {pack.variants?.folders.map(
              (folders, index) =>
                folders.length > 0 && (
                  <label key={index}>
                    Subpack {index + 1}
                    <select
                      value={pack.variants!.selected[index] ?? ""}
                      onChange={(event) => {
                        const { files, selected } = pack.variants!;
                        const loading = pending.current;
                        const next = (
                          loading?.files === files ? (loading.selected ?? selected) : selected
                        ).slice();
                        next[index] = event.target.value;
                        void load(files, next);
                      }}
                    >
                      <option value="">Root</option>
                      {folders.map(([folder, name]) => (
                        <option key={folder} value={folder}>
                          {name}
                        </option>
                      ))}
                    </select>
                  </label>
                ),
            )}
            <Picker
              label="Geometry"
              items={pack.models}
              index={shownModel >= 0 ? shownModel : model}
              onChange={(i) => {
                setFollow(false);
                changeModel(pack, i);
              }}
            />
            <Picker
              label="Texture"
              items={pack.textures}
              index={
                shownTexture >= 0
                  ? shownTexture
                  : session?.preview.fallback
                    ? pack.textures.findIndex((t) => t.url === session.preview.fallback)
                    : texture
              }
              onChange={(i) => {
                setFollow(false);
                if (shownModel >= 0) setModel(shownModel);
                setManual(true);
                setTexture(i);
              }}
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
            {automatic && (
              <>
                <label className="toggle">
                  <input
                    type="checkbox"
                    checked={follow}
                    onChange={(e) => setFollow(e.target.checked)}
                  />{" "}
                  Follow render controllers
                </label>
                {follow && (
                  <div className="controller-state" aria-label="Rendered layers">
                    {layer || "No active layers"}
                  </div>
                )}
              </>
            )}
            {event && (
              <div className="controller-state" aria-label="Latest effect">
                {event}
              </div>
            )}
            {current && (actor || equipment >= 0 || Object.keys(current.display).length > 0) && (
              <label>
                Display context
                <select
                  aria-label="Display context"
                  value={context}
                  onChange={(e) => setContext(e.target.value)}
                >
                  <option value="">Model</option>
                  {!Object.keys(current.display).some((k) => /^first_?person/i.test(k)) && (
                    <option value="firstperson">First person</option>
                  )}
                  {Object.keys(current.display).map((key) => (
                    <option key={key} value={key}>
                      {key.replaceAll("_", " ")}
                    </option>
                  ))}
                </select>
              </label>
            )}
            {current?.bounds.visible_bounds_width && current.bounds.visible_bounds_height ? (
              <label className="toggle">
                <input
                  type="checkbox"
                  checked={bounds}
                  onChange={(e) => setBounds(e.target.checked)}
                />{" "}
                Show visible bounds
              </label>
            ) : null}
            <Accordions defaultValue={["bones"]}>
              {current && session && !imported && (
                <Accordion value="export" title="Export options">
                  <ExportControls
                    key={current.name}
                    name={current.name}
                    java={session.java}
                    settings={settings}
                    onChange={setSettings}
                    onDownload={() => download("parts")}
                    onError={(e) => setError(describeError(e))}
                  />
                </Accordion>
              )}
              {instances.length > 0 && (
                <Accordion value="faces" title="Face materials">
                  {instances.map((id) => (
                    <Picker
                      key={id}
                      label={id}
                      items={pack.textures}
                      empty="Automatic"
                      index={faces[id] ?? -1}
                      onChange={(i) => setFaces({ ...faces, [id]: i })}
                    />
                  ))}
                </Accordion>
              )}
              <Accordion title="Attachments and effects" value="attachments">
                <label className="toggle">
                  <input
                    type="checkbox"
                    checked={markers}
                    onChange={(e) => setMarkers(e.target.checked)}
                  />{" "}
                  Show locators
                </label>
                <label>
                  Attach to
                  <select
                    aria-label="Attach to"
                    value={
                      composition
                        ? "Bone · " + composition[0].parent
                        : anchor || bound || session?.display.anchors()[0] || ""
                    }
                    onChange={(e) => {
                      setComposition(undefined);
                      setAnchor(e.target.value);
                    }}
                  >
                    {session?.display.anchors().map((name) => (
                      <option key={name}>{name}</option>
                    ))}
                  </select>
                </label>
                <Picker
                  label="Equipment"
                  items={[{ label: "Tide blade" }, ...pack.models]}
                  index={equipment}
                  onChange={(i) => {
                    setComposition(undefined);
                    equip(i);
                  }}
                  empty="None"
                />
                {binding && <output aria-label="Bound item">{binding}</output>}
                {equipment > 0 && (
                  <>
                    <label>
                      Item slot
                      <select
                        aria-label="Item slot"
                        value={slot}
                        onChange={(e) => {
                          setAnchor("");
                          setSlot(e.target.value);
                          setComposition(undefined);
                        }}
                      >
                        <option value="slot.weapon.mainhand">Main hand</option>
                        <option value="slot.weapon.offhand">Off hand</option>
                        <option value="slot.armor.head">Head</option>
                      </select>
                    </label>
                    {(composition ||
                      ((anchor || bound).startsWith("Bone · ") &&
                        equipment - 1 !== model &&
                        !imported &&
                        !pack.javaModels?.has(pack.models[equipment - 1].label) &&
                        !session?.display.active())) && (
                      <label className="toggle">
                        <input
                          type="checkbox"
                          checked={!!composition}
                          onChange={(e) =>
                            setComposition(
                              e.target.checked
                                ? [{ index: equipment - 1, parent: (anchor || bound).slice(7) }]
                                : undefined,
                            )
                          }
                        />{" "}
                        Compose with shared atlas
                      </label>
                    )}
                  </>
                )}
                {composition && (
                  <>
                    {composition.slice(1).map(({ index, parent }, i) => (
                      <div key={i}>
                        <label>
                          Part {i + 2}
                          <select
                            value={index}
                            onChange={(e) =>
                              setComposition(
                                composition.map((p, j) =>
                                  j === i + 1 ? { ...p, index: +e.target.value } : p,
                                ),
                              )
                            }
                          >
                            {pack.models.map(
                              (m, k) =>
                                k !== model &&
                                !pack.javaModels?.has(m.label) && (
                                  <option key={k} value={k}>
                                    {m.label}
                                  </option>
                                ),
                            )}
                          </select>
                        </label>
                        <label>
                          Parent {i + 2}
                          <select
                            value={parent}
                            onChange={(e) =>
                              setComposition(
                                composition.map((p, j) =>
                                  j === i + 1 ? { ...p, parent: e.target.value } : p,
                                ),
                              )
                            }
                          >
                            {[
                              ...new Set([
                                parent,
                                ...(current?.bones
                                  .filter((b) => !/^part[0-9]*\./.test(b.name))
                                  .map((b) => b.name) ?? []),
                              ]),
                            ].map((name) => (
                              <option key={name}>{name}</option>
                            ))}
                          </select>
                        </label>
                        <button
                          onClick={() => setComposition(composition.filter((_, j) => j !== i + 1))}
                        >
                          Remove part {i + 2}
                        </button>
                      </div>
                    ))}
                    <button
                      disabled={!session}
                      onClick={() => setComposition([...composition, composition[0]])}
                    >
                      Add shared part
                    </button>
                  </>
                )}
                {equipment >= 0 && !composition && (
                  <label>
                    Item rotation · {angle}°
                    <input
                      aria-label="Item rotation"
                      type="range"
                      min="-180"
                      max="180"
                      value={angle}
                      onChange={(e) => setAngle(+e.target.value)}
                    />
                  </label>
                )}
                <label className="toggle">
                  <input
                    type="checkbox"
                    checked={sound}
                    onChange={(e) => setSound(e.target.checked)}
                  />{" "}
                  Play pack sounds
                </label>
              </Accordion>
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
                      ["variant", "Variant", 0, 15],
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
                <label>
                  Bone bounds
                  <select value={inspected} onChange={(e) => inspect(e.target.value)}>
                    <option value="">Off</option>
                    {current?.bones
                      .filter((b) => b.bounds)
                      .map((b) => (
                        <option key={b.name}>{b.name}</option>
                      ))}
                  </select>
                </label>
                {measured && (
                  <output aria-label="Authored cube bounds">
                    {[measured.minX, measured.minY, measured.minZ].join(", ")} to{" "}
                    {[measured.maxX, measured.maxY, measured.maxZ].join(", ")} px
                  </output>
                )}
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
                  onClick={() => {
                    try {
                      setResult(String(session!.java.evaluate(expression, time.current)));
                    } catch (e) {
                      setResult(describeError(e));
                    }
                  }}
                >
                  Evaluate
                </button>{" "}
                <output>{result}</output>
              </Accordion>
              <Accordion title="Java API" value="java">
                <pre className="model-code">{modelCode}</pre>
                <button onClick={() => navigator.clipboard.writeText(modelCode)}>Copy Java</button>
              </Accordion>
            </Accordions>
          </aside>
        </div>
      );
    }
    return (
      <Suspense fallback={<p>Indexing resources…</p>}>
        <Workspace
          pack={pack}
          page={page}
          reload={(files, selected) => load(files, selected, page)}
          show={(index) => {
            changeModel(pack, index);
            setPage("Models");
          }}
        />
      </Suspense>
    );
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
          <h1>CubeConverter Studio</h1>
          <button
            onClick={async () => {
              const { sampleStack } = await import("./sampleStack");
              void load(sampleStack(), [], page === "Models" ? "Packs" : page);
            }}
          >
            Load sample stack
          </button>
          <label className="primary">
            <FileUp />
            Open files
            <input
              className="sr-only"
              type="file"
              multiple
              accept=".lang,.mcb,.mcskinpack,.json,.png,.jpg,.jpeg,.tga,.zip,.mcpack,.material,.ogg,.wav,.mp3"
              onChange={async (e) => {
                const input = e.currentTarget;
                if (input.files?.length) await load(input.files);
                input.value = "";
              }}
            />
          </label>
          {page === "Models" && (
            <>
              <button
                disabled={
                  !session ||
                  (!imported &&
                    settings.fitting === "custom" &&
                    Math.min(settings.horizontal, settings.below, settings.above) <= 0)
                }
                onClick={() => download()}
              >
                <Download />
                Export Java
              </button>
              <button disabled={!session} onClick={() => download("block")}>
                <Boxes />
                Export block
              </button>
            </>
          )}
        </div>
        <nav role="tablist" className="workspaces" aria-label="Studio workspaces">
          {Object.entries(pages).map(([name, Icon]) => (
            <button
              role="tab"
              aria-selected={page === name}
              key={name}
              aria-current={page === name ? "page" : undefined}
              onKeyDown={(e) => {
                if (e.key !== "ArrowLeft" && e.key !== "ArrowRight") return;
                const tabs = Array.from(e.currentTarget.parentElement!.querySelectorAll("button"));
                const next =
                  tabs[
                    (tabs.indexOf(e.currentTarget) +
                      (e.key === "ArrowLeft" ? -1 : 1) +
                      tabs.length) %
                      tabs.length
                  ];
                e.preventDefault();
                next.focus();
                next.click();
              }}
              tabIndex={page === name ? 0 : -1}
              onClick={() => {
                if (page !== name) {
                  setSession(undefined);
                  setPage(name as Page);
                }
              }}
            >
              <Icon />
              {name}
            </button>
          ))}
        </nav>
        {page === "Models" && <Gallery pack={pack} open={open} />}
        {error && (
          <div role="alert">
            {error} <button onClick={() => setError("")}>Dismiss</button>
          </div>
        )}
        {renderWorkspace()}
        <article id="guide" className="prose">
          <h2>Using the studio</h2>
          <p>
            Select Load sample stack to open two example packs. In Packs, search for en_US.lang.
            Compare both files, change their order and open Languages to see which greeting wins.
            Select the Dusk subpack to change the German greeting. Use Java API to copy a code
            example.
          </p>
          <p>
            Open one or more trusted packs or individual files. You can inspect translations, UI
            definitions, audio and textures without a model. Validation lists problems in the loaded
            files. The pack index target controls version selection for indexed resources. Model
            playback uses 1.26.70.
          </p>
          <p>
            The browser reads ZIP archives locally. Use the Java archive reader for encrypted packs.
            The particle, environment and UI views illustrate selected properties. They do not
            reproduce the full game renderer.
          </p>
          <p>
            Drop a Bedrock geometry JSON, PNG, JPEG or TGA texture and animation JSON together, or
            open a ZIP or .mcpack. Use trusted files only. Choose a geometry, then check the texture
            and clip. The studio uses render controller bindings when available and falls back to
            matching names.
          </p>
          <p>
            Drag to orbit, scroll to zoom and right-drag to pan. Scrub to pause. Filter bones with a
            wildcard such as <code>*arm*</code>. Try <code>q.anim_time</code> in MoLang or change
            ground speed to adjust Pip’s hover. Choose Entity playback to run the pack’s scripts and
            controllers. Change movement and pose in Actor inputs. Select a clip to inspect it on
            its own.
          </p>
          <Callout title="Local preview">
            Files stay in this tab. The studio fetches referenced vanilla controllers and animations
            from Mojang. Pack files take priority. Select a geometry or texture to inspect it
            manually. Enable Follow render controllers to resume automatic selection. Choose an item
            slot to follow an attachable’s bone binding or select a locator manually. For parts
            authored in the same coordinate space and atlas, turn off controller selection, select a
            parent bone and compose the models to export them together. Particle markers show event
            positions. Open Particles to preview an emitter. Sample downloads contain selected
            assets and credits.
          </Callout>
          <p>
            Export Java converts the first visible geometry’s bind pose to a Java item model for
            1.21.11+ by default. Change the rotation format and fitting limits in Export options.
            Export separate items saves a ZIP with each element and its placement in{" "}
            <code>transforms.json</code>. Open standalone Java models with elements to inspect them
            and re-export their original bindings. Supply your own texture at{" "}
            <code>textures/item/preview.png</code>. Playback and hidden bones only affect the
            preview. Export block uses the original model scale and references textures under{" "}
            <code>block/</code>. Face materials use their instance names. Use Face materials to
            preview a different PNG for each instance. Choose a display context to inspect the
            transforms in the pack. Bone bounds measures inflated cubes before rotation. Show
            visible bounds outlines the area the pack declares for visibility checks.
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
