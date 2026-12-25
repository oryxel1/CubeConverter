import { Component, useMemo, useState, type ReactNode } from "react";
import { ArrowDown, ArrowUp, Copy, Search } from "lucide-react";
import { exampleId, galleryFile } from "./gallery";
import { Studio, Viewer } from "./runtime";
import { catalog, pretty, type Catalog, type Entry, type Document } from "./catalog";
import { defaults, downloadModel } from "./exports";
import type { Pack } from "./files";
import type { Page } from "./pages";
import { Media } from "./media";

type Props = {
  pack: Pack;
  page: Exclude<Page, "Models">;
  reload: (files: File[], selection: string[]) => void;
  show: (index: number) => void;
};
const apis = {
  Packs:
    "var order = PackManifest.order(manifests);\n// JVM archive reader. Supply the content key and ID for encrypted packs.\ntry (var archive = BedrockPackIO.open(bytes, key, contentId)) {\n    var view = archive.selectOrBase(subpack);\n    var layer = new PackResources.Layer(name, view);\n}",
  Textures:
    "var atlas = resources.terrainTextures();\nvar sets = resources.textureSets();\nvar animations = resources.flipbooks();\n// JVM image decoder\nvar image = new PackImage(bytes, PackImage.format(path, bytes), maxPixels).image();",
  Entities:
    "var actor = resources.entityDescription(id);\nvar animations = resources.animations();",
  MoLang:
    "var scope = Scope.standard();\nvar rules = MoLangParser.Rules.forPack(version);\nvar nodes = MoLangEngine.parse(expression, rules);\nvar result = MoLangEngine.eval(scope, nodes);",
  Particles: "var particle = resources.particleDefinitions().find(id);",
  Sounds:
    "var metadata = WaveSound.metadata(wavBytes);\nvar event = resources.sounds().definitions().get(id);\nif (event != null) {\n    var samples = event.samples(4096);\n}",
  Environment:
    "var biome = resources.biomes().get(id);\nif (biome != null) {\n    var settings = resources.environment(biome);\n}",
  "JSON UI":
    "var ui = new UiDefinitions();\nui.add(path, document);\nvar control = ui.templates().resolve(id);",
  Languages: 'var table = resources.language("en_US");\nvar result = table.translate(id, "Alex");',
  Skins:
    'var pack = SkinPack.read(document, resources.translations("en_US"));\nvar skins = pack.skins();',
  Conversion:
    'var model = BedrockGeometryModel.fromJson(json).get(0);\nvar item = model.toJavaItemModel("item/preview", ItemExportOptions.MODERN);\nvar block = item.toBlockModel();',
  Validation:
    'var resources = new PackResources(layers, version, problem ->\n    System.err.println(problem.path() + " · " + problem.cause()));\nresources.entities();\nresources.sounds();',
};
class Guard extends Component<{ children: ReactNode }, { error?: string }> {
  state: { error?: string } = {};
  static getDerivedStateFromError(e: unknown) {
    return { error: String(e) };
  }
  render() {
    return this.state.error ? (
      <p role="alert">Cannot inspect this resource. {this.state.error}</p>
    ) : (
      this.props.children
    );
  }
}
function Code({ text }: { text: string }) {
  const [status, set] = useState("Copy");
  return (
    <div className="codebox">
      <button
        onClick={async () => {
          try {
            await navigator.clipboard.writeText(text);
            set("Copied");
          } catch {
            set("Select text to copy");
          }
        }}
      >
        <Copy />
        {status}
      </button>
      <pre>{text}</pre>
    </div>
  );
}
function Layers({ pack, reload }: Props) {
  const stack = pack.stack;
  if (!stack) {
    const id = exampleId(pack);
    return id ? (
      <button onClick={() => reload([galleryFile(id)], [])}>Inspect {id}.mcpack</button>
    ) : null;
  }
  const selection = pack.variants?.selected ?? [];
  function move(i: number, j: number) {
    const files = stack!.layers.map((layer) => layer.file);
    [files[i], files[j]] = [files[j], files[i]];
    const order = files
      .map((file) => stack!.layers.find((layer) => layer.file === file)?.archive)
      .filter((i) => i !== undefined);
    reload(
      files,
      order.map((k) => selection[k] ?? ""),
    );
  }
  return (
    <div className="layers">
      <p>Resolved order · lowest priority first. Dependencies take precedence over manual order.</p>
      {stack.layers.map(({ name, archive }, i) => {
        const index = i;
        const folders = archive === undefined ? undefined : pack.variants?.folders[archive];
        return (
          <div className="line" key={i}>
            <strong>
              {i + 1} · {name}
            </strong>
            {folders?.length && archive !== undefined ? (
              <select
                aria-label={"Subpack for " + name}
                value={selection[archive] ?? ""}
                onChange={(e) => {
                  const next = selection.slice();
                  next[archive] = e.target.value;
                  reload(stack.files, next);
                }}
              >
                <option value="">Root</option>
                {folders.map(([id, label]) => (
                  <option key={id} value={id}>
                    {label}
                  </option>
                ))}
              </select>
            ) : null}
            <button
              aria-label={"Lower " + name}
              disabled={index === 0}
              onClick={() => move(index, index - 1)}
            >
              <ArrowUp />
            </button>
            <button
              aria-label={"Raise " + name}
              disabled={index === stack.layers.length - 1}
              onClick={() => move(index, index + 1)}
            >
              <ArrowDown />
            </button>
          </div>
        );
      })}
    </div>
  );
}
function result(read: () => ReactNode) {
  try {
    return read();
  } catch (e) {
    return <p role="alert">{String(e)}</p>;
  }
}
function Molang() {
  const [expr, set] = useState("math.sin(q.anim_time * 90) * v.scale");
  const [values, bind] = useState('{"q.anim_time": 1, "v.scale": 2}');
  return (
    <>
      <label>
        Expression
        <textarea value={expr} onChange={(e) => set(e.target.value)} />
      </label>
      <label>
        Queries, variables and context
        <input value={values} onChange={(e) => bind(e.target.value)} />
      </label>
      <div className="line">
        <button onClick={() => set("1 || 0 && 0")}>Compare operator precedence</button>
        <button onClick={() => set("math.sin(q.anim_time * 90) * v.scale")}>
          Use input values
        </button>
      </div>
      {["1.17.0", "1.18.10", "1.26.70"].map((v) => (
        <div className="rule" key={v}>
          <strong>{v}</strong>
          {result(() => {
            const data = JSON.parse(Studio.molang(expr, v, values));
            return (
              <>
                <span>{data.rules}</span>
                <output>{data.value}</output>
                <pre>{data.parsed.join("\n")}</pre>
                <details>
                  <summary>Syntax tree</summary>
                  <Code text={pretty(data.tree)} />
                </details>
              </>
            );
          })}
        </div>
      ))}
    </>
  );
}
function Translation({ entry }: { entry: Entry }) {
  const [args, set] = useState("Alex");
  return (
    <>
      <label>
        Arguments · comma separated
        <input value={args} onChange={(e) => set(e.target.value)} />
      </label>
      {Object.entries(entry.value).map(([locale, text]) => (
        <div className="rule" key={locale}>
          <strong>{locale}</strong>
          <span>{text ?? "Missing translation"}</span>
          <output>
            {(text ?? entry.value.en_US) != null
              ? Studio.translate(
                  JSON.stringify({ [entry.name]: text ?? entry.value.en_US }),
                  entry.name,
                  JSON.stringify(args.split(",").map((a) => a.trim())),
                ) + (text === null ? " (en_US)" : "")
              : "—"}
          </output>
        </div>
      ))}
    </>
  );
}
function Control({ data }: { data: Document }) {
  if (!data || data.visible === false) return null;
  return (
    <div className="control">
      {String(data.text ?? data.type ?? "")}
      {Array.isArray(data.controls) &&
        data.controls.flatMap((c: Document, i: number) =>
          Object.entries(c).map(([name, value]) => <Control key={name + i} data={value} />),
        )}
    </div>
  );
}
function UI({ input, name }: { input: string; name: string }) {
  const [bindings, set] = useState('{"#title":"Workshop","#power":85}');
  const [expr, edit] = useState("(#power > 0)");
  return (
    <>
      <label>
        Bindings and variables
        <input value={bindings} onChange={(e) => set(e.target.value)} />
      </label>
      <label>
        Binding expression
        <input value={expr} onChange={(e) => edit(e.target.value)} />
      </label>
      {result(() => {
        const data = JSON.parse(Studio.ui(input, name, bindings, expr));
        return (
          <>
            <div className="checker">
              <Control data={data.control} />
            </div>
            <p>Expression result · {pretty(data.expression)}</p>
            <div className="compare">
              <div>
                Inherited template
                <Code text={pretty(data.template)} />
              </div>
              <div>
                Resolved properties
                <Code text={pretty(data.control)} />
              </div>
            </div>
          </>
        );
      })}
    </>
  );
}
function Conversion({ pack, entry }: { pack: Pack; entry: Entry }) {
  const [kind, set] = useState<"item" | "block" | "parts">("item");
  const { doc, index, label } = pack.models[entry.value.i];
  return (
    <>
      <div className="line">
        {(["item", "block", "parts"] as const).map((k) => (
          <button key={k} aria-pressed={kind === k} onClick={() => set(k)}>
            {k}
          </button>
        ))}
      </div>
      {result(() => {
        const java = new Viewer(doc, index);
        const target =
          kind === "block"
            ? java.exportBlock(label)
            : kind === "parts"
              ? java.exportParts(label)
              : java.exportItem(label, defaults.rotation, defaults.fitting);
        return (
          <>
            <button onClick={() => downloadModel(java, label, kind, defaults)}>
              Download {kind}
            </button>
            <div className="compare">
              <div>
                {entry.kind} input
                <Code text={pretty(entry.value.source["studio:java"] ?? entry.value.source)} />
              </div>
              <div>
                Java {kind}
                <Code text={pretty(JSON.parse(target))} />
              </div>
            </div>
          </>
        );
      })}
    </>
  );
}
function Preview({ entry, data, ...props }: Props & { entry: Entry; data: Catalog }) {
  const { page, pack, show } = props;
  switch (page) {
    case "MoLang":
      return <Molang />;
    case "Languages":
      return <Translation entry={entry} />;
    case "JSON UI":
      return <UI input={data.input} name={entry.name} />;
    case "Conversion":
      return <Conversion pack={pack} entry={entry} />;
    case "Packs":
      return (
        <>
          {data.sources.get(entry.name)?.map(({ asset, layer }, i) => (
            <details key={i} open={!i}>
              <summary>
                {i ? "Overridden" : "Active"} · {layer} / {asset.source} · {asset.size} B
              </summary>
              {asset.raw !== undefined && <Code text={asset.raw} />}
            </details>
          ))}
        </>
      );
    case "Validation":
      return <p>{entry.name}</p>;
    case "Entities":
      return (
        <>
          {Object.entries(entry.value.geometry ?? {}).map(([alias, name]) => {
            const index = pack.models.findIndex((m) => m.label === name);
            return (
              <button key={alias} disabled={index < 0} onClick={() => show(index)}>
                {alias} → {String(name)}
              </button>
            );
          })}
          {(entry.value.render_controllers ?? []).map((ref: string | Document, i: number) => {
            const name = typeof ref === "string" ? ref : Object.keys(ref)[0];
            return (
              <details key={i}>
                <summary>Render → {name}</summary>
                <Code text={pretty(data.graph.get(name) ?? "External reference")} />
              </details>
            );
          })}
          {Object.entries(entry.value.animations ?? {}).map(([alias, id]) => (
            <details key={alias}>
              <summary>
                {alias} → {String(id)}
              </summary>
              <Code text={pretty(data.graph.get(String(id)) ?? "External reference")} />
            </details>
          ))}
          {Object.entries<Document>(entry.value.states ?? {}).map(([state, body]) => (
            <div className="rule" key={state}>
              <strong>{state}</strong>
              {Array.isArray(body?.transitions) &&
                body.transitions.map((t: unknown, i: number) => <pre key={i}>→ {pretty(t)}</pre>)}
            </div>
          ))}
          <Code text={pretty(entry.value)} />
        </>
      );
    default:
      return <Media page={page} pack={pack} entry={entry} data={data} />;
  }
}
function Browser(props: Props & { data: Catalog }) {
  const { page, data } = props;
  const [query, filter] = useState(""),
    [index, select] = useState(0),
    [tab, setTab] = useState("Preview");
  const [limit, expand] = useState(100);
  const entries = data.lists.get(page) ?? [];
  const filtered = entries.filter((item) =>
    (item.name + " " + item.kind).toLowerCase().includes(query.toLowerCase()),
  );
  const entry = filtered[index] ?? filtered[0];
  const api =
    (/\bid\b/.test(apis[page]) ? "String id = " + JSON.stringify(entry?.name ?? "") + ";\n" : "") +
    apis[page];
  return (
    <div className="catalog">
      {page !== "MoLang" && (
        <div className="list">
          <label>
            <Search />
            <input
              aria-label="Filter resources"
              placeholder={"Filter " + entries.length + " entries"}
              value={query}
              onChange={(e) => {
                filter(e.target.value);
                select(0);
                setTab("Preview");
              }}
            />
          </label>
          {filtered.slice(0, limit).map((item, i) => (
            <button
              key={i}
              aria-pressed={item === entry}
              onClick={() => {
                select(i);
                setTab("Preview");
              }}
            >
              <span>{item.kind}</span>
              {item.name}
            </button>
          ))}
          {filtered.length > limit && (
            <button onClick={() => expand(limit + 100)}>
              Show more · {filtered.length - limit} remaining
            </button>
          )}
        </div>
      )}
      <div className="inspector">
        <div className="line">
          {[
            "Preview",
            ...(entry?.source ? ["Source"] : []),
            ...(entry && !["MoLang", "Validation"].includes(page) ? ["Resolved"] : []),
            "Java API",
          ].map((t) => (
            <button key={t} aria-pressed={tab === t} onClick={() => setTab(t)}>
              {t}
            </button>
          ))}
        </div>
        <h3>{entry?.name ?? page}</h3>
        {entry?.path && entry.path !== entry.name && (
          <p>
            {data.sources.get(entry.path)?.[0].layer} / {entry.path}
          </p>
        )}
        {tab === "Java API" ? (
          <>
            <p>
              Java usage with your own inputs. Archive I/O and JVM image adapters run outside the
              browser.
            </p>
            <Code text={api} />
          </>
        ) : !entry ? (
          <p>
            {query
              ? "No matches."
              : page === "Validation"
                ? "No problems found in the checked resources."
                : "No matching resources. Open files or load the sample stack."}
          </p>
        ) : (
          <Guard key={index + query + tab}>
            {tab === "Preview" ? (
              <Preview {...props} entry={entry} />
            ) : tab === "Resolved" && page === "JSON UI" ? (
              <Code
                text={pretty(JSON.parse(Studio.ui(data.input, entry.name, "{}", "")).template)}
              />
            ) : (
              <Code
                text={
                  tab === "Source"
                    ? (entry.source ?? "See Packs for original files.")
                    : pretty(entry.value)
                }
              />
            )}
          </Guard>
        )}
      </div>
    </div>
  );
}
function Explorer(props: Props & { version: string }) {
  const data = useMemo(() => catalog(props.pack, props.version), [props.pack, props.version]);
  return <Browser {...props} data={data} key={props.page} />;
}
export default function Workspace(props: Props) {
  const [version, set] = useState("1.26.70");
  return (
    <div
      className="workspace"
      onDragOver={(e) => e.preventDefault()}
      onDrop={(e) => {
        e.preventDefault();
        props.reload(Array.from(e.dataTransfer.files), []);
      }}
    >
      <div className="line">
        <h2>{props.page}</h2>
        <label>
          Pack index target{" "}
          <select value={version} onChange={(e) => set(e.target.value)}>
            {["1.26.70", "1.21.0", "1.18.10", "1.17.0"].map((v) => (
              <option key={v}>{v}</option>
            ))}
          </select>
        </label>
      </div>
      {props.page === "Packs" && <Layers {...props} />}
      {props.page === "Validation" && (
        <p>
          Checks loaded documents, dependencies, engine requirements and local references. Vanilla
          resources may supply missing entries.
        </p>
      )}
      <Guard
        key={version + (props.pack.stack?.files.map((f) => f.name + f.lastModified).join() ?? "")}
      >
        <Explorer {...props} version={version} />
      </Guard>
    </div>
  );
}
