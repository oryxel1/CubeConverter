import { useEffect, useRef, useState } from "react";
import { pretty, audioURL, type Sample, type Document, type Catalog, type Entry } from "./catalog";
import type { Pack } from "./files";
import { textureURL } from "./textures";
import { prepare } from "./preview";
import { mount } from "./scene";
import { inputs } from "./actors";

function Sound({ samples, pack }: { samples: Sample[]; pack: Pack }) {
  const [index, select] = useState(0),
    [speed, pitch] = useState(1),
    [gain, volume] = useState(1);
  const audio = useRef<HTMLAudioElement>(null);
  const sample = samples[index] ?? samples[0];
  function play(i: number) {
    const s = samples[i],
      url = audioURL(pack, s.name);
    select(i);
    if (!url) return;
    const player = audio.current!;
    player.src = url;
    player.preservesPitch = false;
    player.playbackRate = Math.max(0.25, Math.min(4, speed * s.pitch));
    player.volume = Math.max(0, Math.min(1, gain * s.volume));
    void player.play().catch(() => {
      /* The browser's native controls report unsupported formats. */
    });
  }
  const total = samples.reduce((n, s) => n + s.weight, 0);
  if (!sample) return <p>No samples resolved.</p>;
  return (
    <>
      <audio controls ref={audio} />
      <label>
        Pitch multiplier · {speed}
        <input
          type="range"
          min=".25"
          max="2"
          step=".05"
          value={speed}
          onChange={(e) => pitch(+e.target.value)}
        />
      </label>
      <label>
        Volume · {Math.round(gain * 100)}%
        <input
          type="range"
          min="0"
          max="1"
          step=".01"
          value={gain}
          onChange={(e) => volume(+e.target.value)}
        />
      </label>
      <button
        onClick={() => {
          let r = Math.random() * total;
          const i = samples.findIndex((s) => (r -= s.weight) < 0);
          play(Math.max(0, i));
        }}
      >
        Play weighted sample
      </button>
      {samples.map((s, i) => (
        <button
          key={i}
          aria-pressed={i === index}
          disabled={!audioURL(pack, s.name)}
          onClick={() => play(i)}
        >
          {s.name} · {s.pitch}× · {Math.round((100 * s.weight) / total)}%
        </button>
      ))}
    </>
  );
}
function Strip({ url, book }: { url: string; book: Document }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const [paused, pause] = useState(false);
  const [error, set] = useState("");
  useEffect(() => {
    const image = new Image(),
      ctx = canvas.current!.getContext("2d")!;
    let frame = 0;
    image.onload = () => {
      const size = image.width,
        count = book.count || image.height / size,
        frames: number[] = book.frames;
      if (
        !Number.isInteger(image.height / size) ||
        count > image.height / size ||
        frames.some((i) => i >= image.height / size)
      )
        return set("Frame outside the image.");
      ctx.imageSmoothingEnabled = false;
      const draw = (time: number) => {
        const n = time / (50 * book.ticks);
        const paint = (i: number, opacity: number) => {
          ctx.globalAlpha = opacity;
          ctx.drawImage(
            image,
            0,
            size * (frames.length ? frames[i % frames.length] : i % count),
            size,
            size,
            0,
            0,
            256,
            256,
          );
        };
        ctx.clearRect(0, 0, 256, 256);
        paint(Math.floor(n), 1);
        if (book.blend) paint(Math.floor(n) + 1, n % 1);
        if (!paused) frame = requestAnimationFrame(draw);
      };
      draw(performance.now());
    };
    image.src = url;
    return () => {
      image.onload = null;
      cancelAnimationFrame(frame);
    };
  }, [book, url, paused]);
  return (
    <>
      <div className="checker">
        <canvas width="256" height="256" ref={canvas} />
      </div>
      {error || (
        <button onClick={() => pause(!paused)}>{paused ? "Play" : "Pause"} flipbook</button>
      )}
    </>
  );
}
function Skin({ skin, pack }: { skin: Document; pack: Pack }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const [error, set] = useState("");
  useEffect(() => {
    let disposed = false,
      display: ReturnType<typeof mount> | undefined;
    async function render() {
      const url = textureURL(pack, skin.texture);
      if (!url) throw Error("Missing skin image");
      const image = new Image();
      image.src = url;
      await image.decode();
      if (disposed) return;
      const legacy = image.height * 2 === image.width,
        arm = skin.geometry.endsWith("Slim") ? 3 : 4;
      const cubes: Document[] = [];
      function part(
        origin: number[],
        size: number[],
        uv: number[],
        overlay: number[],
        mirror = false,
      ) {
        cubes.push({ origin, size, uv, mirror });
        if (!legacy || (size[0] === 8 && size[1] === 8))
          cubes.push({ origin, size, uv: overlay, inflate: 0.25 });
      }
      part([-4, 24, -4], [8, 8, 8], [0, 0], [32, 0]);
      part([-4, 12, -2], [8, 12, 4], [16, 16], [16, 32]);
      part([-4 - arm, 12, -2], [arm, 12, 4], [40, 16], [40, 32]);
      part([4, 12, -2], [arm, 12, 4], legacy ? [40, 16] : [32, 48], [48, 48], legacy);
      part([-4, 0, -2], [4, 12, 4], [0, 16], [0, 32]);
      part([0, 0, -2], [4, 12, 4], legacy ? [0, 16] : [16, 48], [0, 48], legacy);
      const doc = JSON.stringify({
        format_version: "1.12.0",
        "minecraft:geometry": [
          {
            description: {
              identifier: "geometry.preview",
              texture_width: 64,
              texture_height: legacy ? 32 : 64,
            },
            bones: [{ name: "body", pivot: [0, 0, 0], cubes }],
          },
        ],
      });
      const model = pack.models.find((m) => m.label === skin.geometry) ?? {
        label: "geometry.preview",
        index: 0,
        doc,
      };
      const preview = await prepare(
        { models: [model], textures: [{ label: skin.texture, url }], clips: [] },
        0,
        0,
        false,
        false,
      );
      if (!disposed)
        display = mount(canvas.current!, preview, preview.java.sample(0, 1, inputs(0, {})));
    }
    render().catch((e) => {
      if (!disposed) set(String(e));
    });
    return () => {
      disposed = true;
      display?.dispose();
    };
  }, [skin, pack]);
  return (
    <>
      {error}
      <div className="viewport">
        <canvas ref={canvas} aria-label="Interactive skin" />
      </div>
    </>
  );
}
const number = (x: unknown, fallback: number) =>
  Number.isFinite(Number(x)) ? Number(x) : fallback;
function Particles({ effect, pack }: { effect: Document; pack: Pack }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const [rate, set] = useState(1);
  const [paused, pause] = useState(() => matchMedia("(prefers-reduced-motion: reduce)").matches);
  const elapsed = useRef(0);
  useEffect(() => {
    const ctx = canvas.current!.getContext("2d")!,
      c = effect.components ?? {};
    const get = (key: string) => c["minecraft:" + key];
    const steady = get("emitter_rate_steady"),
      bill = get("particle_appearance_billboard");
    const age = Math.max(
      0.05,
      Math.min(60, number(get("particle_lifetime_expression")?.max_lifetime, 2)),
    );
    const count = Math.max(
      1,
      Math.min(
        300,
        number(steady?.max_particles, 300),
        Math.ceil(number(steady?.spawn_rate, 16) * age),
      ),
    );
    const speed = number(get("particle_initial_speed"), 1);
    const gravity = number(get("particle_motion_dynamic")?.linear_acceleration?.[1], 0);
    const tint = get("particle_appearance_tinting")?.color;
    const colors = Object.values(tint?.gradient ?? [tint]).filter(
      (s): s is string => typeof s === "string" && /^#[a-f0-9]{6}$/i.test(s),
    );
    const uv = bill?.uv,
      texture = textureURL(
        pack,
        String(effect.description?.basic_render_parameters?.texture ?? ""),
      ),
      image = new Image();
    if (texture) image.src = texture;
    const radius = Math.min(64, Math.max(1, number(bill?.size?.[0], 0.07) * 60));
    let frame = 0,
      last = performance.now();
    function draw(now: number) {
      elapsed.current += Math.max(0, now - last) * 0.001 * rate;
      last = now;
      ctx.clearRect(0, 0, 720, 360);
      for (let i = 0; i < count; i++) {
        const t = (elapsed.current + (age * i) / count) % age,
          angle = i * 2.4;
        const x = 360 + Math.sin(angle) * t * speed * 55,
          y = 284 - 64 * (t * speed * (0.6 + 0.4 * Math.cos(angle)) + (gravity * t * t) / 2);
        ctx.globalAlpha = Math.min(1, (1 - t / age) * 4);
        if (image.naturalWidth) {
          const sx = image.width / number(uv?.texture_width, image.width),
            sy = image.height / number(uv?.texture_height, image.height);
          ctx.drawImage(
            image,
            number(uv?.uv?.[0], 0) * sx,
            number(uv?.uv?.[1], 0) * sy,
            number(uv?.uv_size?.[0], image.width / sx) * sx,
            number(uv?.uv_size?.[1], image.height / sy) * sy,
            x,
            y,
            radius * 2,
            radius * 2,
          );
          ctx.globalAlpha *= 0.55;
        }
        ctx.fillStyle = colors[Math.floor((t / age) * colors.length)] ?? "#ffbb67";
        ctx.fillRect(x, y, radius * 2, radius * 2);
      }
      if (!paused) frame = requestAnimationFrame(draw);
    }
    frame = requestAnimationFrame(draw);
    return () => cancelAnimationFrame(frame);
  }, [effect, rate, pack, paused]);
  return (
    <>
      <canvas width="720" height="360" ref={canvas} aria-label="Emitter preview" />
      <button onClick={() => pause(!paused)}>{paused ? "Play" : "Pause"} particles</button>
      <label>
        Simulation speed · {rate}×
        <input
          type="range"
          min=".1"
          max="2"
          step=".1"
          value={rate}
          onChange={(e) => set(+e.target.value)}
        />
      </label>
      <p>
        Approximate 2D motion with numeric settings and sprite UVs. Expressions and events remain in
        the definition.
      </p>
      {Object.entries<Document>(effect.curves ?? {}).map(([name, curve]) => (
        <div key={name}>
          {name} · {curve.type}
          {Array.isArray(curve.nodes) && (
            <svg className="plot" viewBox="0 0 300 80">
              <polyline
                stroke="currentColor"
                fill="none"
                strokeWidth="2"
                points={curve.nodes
                  .map((n: unknown, i: number) =>
                    [(i * 300) / Math.max(1, curve.nodes.length - 1), 70 - number(n, 0) * 60].join(
                      ",",
                    ),
                  )
                  .join(" ")}
              />
            </svg>
          )}
        </div>
      ))}
    </>
  );
}
function Environment({ value }: { value: Document }) {
  const [time, set] = useState(12);
  const color = (x: unknown, base: string) =>
    typeof x === "string" && /^#[0-9a-f]{6}$/i.test(x) ? x : base;
  const fog = (value.settings?.fog ?? value).distance?.air;
  const curve = Object.entries<number>(
    value.sunIlluminance ?? value.directional_lights?.orbital?.sun?.illuminance ?? {},
  )
    .map(([k, v]) => [Number(k), Number(v)])
    .sort((a, b) => a[0] - b[0]);
  const t = time / 24;
  const before = curve.filter(([x]) => x <= t).at(-1) ?? curve[0],
    after = curve.find(([x]) => x > t) ?? before;
  const lux = before
    ? before[1] + ((after[1] - before[1]) * (t - before[0])) / (after[0] - before[0] || 1)
    : undefined;
  const daylight =
    lux === undefined ? Math.sin((time * Math.PI) / 24) : Math.min(1, Math.max(0, lux / 90000));
  return (
    <>
      <svg className="landscape" viewBox="0 0 640 280" aria-label="Biome color study">
        <rect width="640" height="280" fill={color(value.sky, "#688ab7")} />
        <circle cx={time * 26.7} cy={198 - daylight * 148} r="24" fill="#ffeaab" />
        <path d="M0 130L90 112L190 160L295 90L380 170L510 108L640 154V230H0Z" fill="#33475c" />
        <rect
          width="640"
          height="215"
          fill={color(fog?.fog_color, "#ffd9a1")}
          opacity={fog?.fog_color ? 0.34 : 0.1}
        />
        <rect y="210" width="640" height="70" fill={color(value.water, "#206587")} />
        <rect width="640" height="280" fill="#101426" opacity={0.88 * (1 - daylight)} />
      </svg>
      <label>
        Time of day · {time}:00 {lux !== undefined && " · " + Math.round(lux) + " lux"}
        <input type="range" min="0" max="23" value={time} onChange={(e) => set(+e.target.value)} />
      </label>
      <p>Color study with illustrative daylight and fallback colors for absent settings.</p>
    </>
  );
}
export function Media({
  entry,
  pack,
  page,
  data,
}: {
  entry: Entry;
  pack: Pack;
  page: string;
  data: Catalog;
}) {
  const { kind, value, name } = entry;
  if (page === "Skins")
    return (
      <>
        {/^geometry\.humanoid\.custom(Slim)?$/.test(kind) ||
        pack.models.some((m) => m.label === kind) ? (
          <Skin skin={value} pack={pack} />
        ) : (
          <p>Custom geometry unavailable · {kind}</p>
        )}
        <p>
          {kind} · {value.type}
        </p>
      </>
    );
  if (page === "Sounds")
    return (
      <>
        {value.audio && (
          <p>
            {value.audio.rate} Hz · {value.audio.bits} bit · {value.audio.channels} channels ·{" "}
            {(value.audio.frames / value.audio.rate).toFixed(2)} s
          </p>
        )}
        {kind === "Music" && (
          <p>
            {value.event} · Delay {value.minDelay}–{value.maxDelay}
          </p>
        )}
        <Sound samples={value.samples} pack={pack} />
      </>
    );
  if (page === "Environment")
    return (
      <>
        <Environment value={value} />
        <pre>{pretty(value)}</pre>
      </>
    );
  if (page === "Particles") return <Particles effect={value} pack={pack} />;
  const path = (key: string) =>
    textureURL(pack, key) ?? pack.textures.find((t) => t.label === key)?.url;
  const url = value.path && path(value.path);
  const dir = name.slice(0, name.lastIndexOf("/") + 1);
  const variants =
    kind === "Item"
      ? Object.values<string>(value.icons).flatMap(
          (id) => data.index.tiles["Items / " + id]?.variants.flat() ?? [],
        )
      : value.variants?.flat();
  return (
    <>
      {kind === "Flipbook" && url ? (
        <Strip book={value} url={url} />
      ) : (
        url && (
          <div className="checker">
            <img src={url} alt={name} />
          </div>
        )
      )}
      {kind === "Texture set" &&
        Object.entries(value).map(([k, v]) => (
          <div key={k}>
            <strong>{k}</strong> · {pretty(v)}
            {typeof v === "string" && path(dir + v) && (
              <div className="checker">
                <img src={path(dir + v)} alt={k} />
              </div>
            )}
          </div>
        ))}
      {variants?.map((v: Document, i: number) => (
        <div key={i}>
          {v.path} · Weight {v.weight}
          <div className="checker">
            {path(v.path) ? <img src={path(v.path)} alt={v.path} /> : "Missing texture"}
          </div>
        </div>
      ))}
      <pre>{pretty(value)}</pre>
    </>
  );
}
