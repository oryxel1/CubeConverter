// The atlas is a strip of solid swatches. Each cube takes one swatch on all six sides.
export const colors = [
  "#ffa230",
  "#273450",
  "#77f5e1",
  "#ef6448",
  "#fff0ca",
  "#597294",
  "#55765b",
  "#9cd955",
  "#934b2c",
  "#ffdb69",
  "#865ad5",
  "#c39bff",
  "#3487a1",
  "#d7e5ef",
  "#bf3946",
  "#694438",
];
const atlas = document.createElement("canvas");
atlas.width = colors.length;
atlas.height = 1;
const ctx = atlas.getContext("2d")!;
colors.forEach((color, x) => {
  ctx.fillStyle = color;
  ctx.fillRect(x, 0, 1, 1);
});
function box(origin: number[], size: number[], color: number) {
  const uv = Object.fromEntries(
    ["north", "east", "south", "west", "up", "down"].map((side) => [
      side,
      { uv: [color, 0], uv_size: [1, 1] },
    ]),
  );
  return { origin, size, uv };
}
const bones = [
  {
    name: "body",
    pivot: [0, 7, 0],
    cubes: [
      box([-4, 3, -3], [8, 7, 6], 0),
      box([-3, 4, -3.3], [6, 4, 1], 1),
      box([-2, 5, -3.6], [4, 2, 1], 2),
      box([-3, 2, -2], [6, 1, 4], 5),
      box([-2, 1, -1], [4, 1, 2], 2),
    ],
  },
  {
    name: "head",
    parent: "body",
    pivot: [0, 10, 0],
    cubes: [
      box([-6, 10, -4], [12, 8, 8], 0),
      box([-5, 11, -4.5], [10, 6, 1], 1),
      box([-3, 13, -5], [2, 3, 1], 2),
      box([1, 13, -5], [2, 3, 1], 2),
      box([-1, 18, -1], [2, 3, 2], 5),
      box([-1.5, 21, -1.5], [3, 2, 3], 3),
    ],
  },
  ...[-1, 1].map((s) => ({
    name: s < 0 ? "left" : "right",
    parent: "body",
    pivot: [5 * s, 8, 0],
    cubes: [
      box([5 * s - 1, 5, -2], [2, 4, 4], 5),
      box([5 * s - 1.5, 3, -2], [3, 3, 4], 4),
      box([5 * s - 1.5, 4, -2.1], [3, 1, 4.2], 3),
    ],
  })),
];
export const example = {
  models: [
    {
      label: "Pip",
      index: 0,
      doc: JSON.stringify({
        format_version: "1.12.0",
        "minecraft:geometry": [
          {
            description: {
              identifier: "geometry.pip",
              texture_width: colors.length,
              texture_height: 1,
            },
            bones,
          },
        ],
      }),
    },
  ],
  textures: [{ label: "Sunrise", url: atlas.toDataURL() }],
  clips: [
    {
      label: "Hover",
      body: JSON.stringify({
        loop: true,
        animation_length: 4,
        bones: {
          body: { position: [0, "math.sin(q.anim_time * 180) * (1 + q.ground_speed)", 0] },
          head: { rotation: [0, "math.sin(q.anim_time * 90) * 28", 0] },
          right: {
            rotation: {
              "0": [0, 0, 0],
              "1": [0, 0, -130],
              "1.5": [0, 0, -95],
              "2": [0, 0, -130],
              "3": [0, 0, 0],
            },
          },
        },
      }),
    },
  ],
};

type Bone = { name: string; parent?: string; pivot: number[]; cubes: ReturnType<typeof box>[] };
function bone(name: string, pivot: number[], cubes: Bone["cubes"], parent?: string): Bone {
  return { name, pivot, cubes, parent };
}
const sides = [-1, 1];
const hover = [0, "math.sin(q.anim_time * 180)", 0];
const spin = [0, "q.anim_time * 90", 0];
function sample(id: string, label: string, clip: string, bones: Bone[], tracks: object) {
  return {
    models: [
      {
        label,
        index: 0,
        doc: JSON.stringify({
          format_version: "1.12.0",
          "minecraft:geometry": [
            {
              description: {
                identifier: "geometry." + id,
                texture_width: colors.length,
                texture_height: 1,
              },
              bones,
            },
          ],
        }),
      },
    ],
    textures: example.textures,
    clips: [
      { label: clip, body: JSON.stringify({ animation_length: 4, loop: true, bones: tracks }) },
    ],
  };
}

const dragon = sample(
  "dragon",
  "Mosswing",
  "Glide",
  [
    bone(
      "body",
      [0, 9, 0],
      [
        box([-4, 6, -5], [8, 7, 12], 6),
        box([-3, 6, -5.5], [6, 4, 10], 7),
        box([-2, 8, 7], [4, 4, 7], 6),
        box([-1, 9, 14], [2, 2, 5], 7),
        ...[0, 4, 8].map((z) => box([-1, 12, z], [2, 3, 2], 9)),
      ],
    ),
    bone(
      "head",
      [0, 11, -4],
      [
        box([-5, 10, -13], [10, 8, 9], 6),
        box([-4, 10, -17], [8, 4, 5], 7),
        ...sides.flatMap((s) => [
          box([s * 3 - 1, 14, -13.5], [2, 3, 1], 9),
          box([s * 3 - 0.5, 14, -14], [1, 2, 1], 1),
          box([s * 3 - 1, 18, -8], [2, 3, 2], 4),
          box([s * 2 - 0.5, 14, -16], [1, 1, 1], 6),
        ]),
      ],
      "body",
    ),
    ...sides.map((s) =>
      bone(
        s < 0 ? "port" : "starboard",
        [s * 4, 11, 0],
        [
          box([s * 11 - 7, 11, -3], [14, 2, 2], 6),
          box([s * 10 - 6, 11, -1], [12, 1, 5], 7),
          box([s * 8 - 4, 11, 4], [8, 1, 3], 7),
          box([s * 16 - 1, 11, -4], [2, 2, 2], 4),
        ],
        "body",
      ),
    ),
  ],
  {
    body: { position: hover },
    head: { rotation: [0, "12 * math.sin(q.anim_time * 90)", 0] },
    port: { rotation: [0, 0, "18 + 24 * math.sin(q.anim_time * 180)"] },
    starboard: { rotation: [0, 0, "-18 - 24 * math.sin(q.anim_time * 180)"] },
  },
);

const golem = sample(
  "golem",
  "Brass golem",
  "March",
  [
    bone(
      "torso",
      [0, 10, 0],
      [
        box([-5, 8, -4], [10, 10, 8], 5),
        box([-4, 10, -5], [8, 6, 2], 1),
        box([-2, 11, -6], [4, 4, 1], 0),
        box([-1, 12, -6.2], [2, 2, 1], 9),
        box([-4, 18, -3], [8, 5, 6], 1),
        box([-3, 20, -3.3], [6, 1, 1], 2),
        box([-5, 22, -4], [10, 2, 8], 0),
      ],
    ),
    ...sides.flatMap((s) => [
      bone(
        "arm" + s,
        [s * 8, 16, 0],
        [box([s * 8 - 3, 14, -4], [6, 6, 8], 0), box([s * 8 - 2, 9, -2], [4, 5, 4], 1)],
        "torso",
      ),
      bone(
        "fist" + s,
        [s * 8, 10, 0],
        [box([s * 8 - 3, 5, -3], [6, 6, 6], 5), box([s * 8 - 3, 8, -3.2], [6, 2, 7], 9)],
        "arm" + s,
      ),
      bone(
        "leg" + s,
        [s * 3, 9, 0],
        [box([s * 3 - 2, 2, -2], [4, 6, 4], 1), box([s * 3 - 2.5, 0, -4], [5, 4, 7], 5)],
        "torso",
      ),
    ]),
  ],
  Object.fromEntries(
    sides.flatMap((s) =>
      ["arm", "leg", "fist"].map((part) => [
        part + s,
        {
          rotation: [
            (part === "leg" ? -25 : part === "arm" ? 25 : 10) * s +
              " * math.sin(q.anim_time * 180)",
            0,
            0,
          ],
        },
      ]),
    ),
  ),
);

const chest = sample(
  "chest",
  "Treasure chest",
  "Unlock",
  [
    bone(
      "base",
      [0, 0, 0],
      [
        box([-8, 0, -5], [16, 8, 10], 8),
        box([-8, 0, -5.2], [16, 1, 10.4], 15),
        ...sides.map((s) => box([s * 6 - 1, 0, -5.4], [2, 8, 10.8], 1)),
        ...[-5, -2, 1, 4].map((x, i) => box([x, 8, -3], [3, 1 + (i % 2), 6], i === 2 ? 2 : 9)),
      ],
    ),
    bone(
      "lid",
      [0, 8, 5],
      [
        box([-8, 8, -5.5], [16, 4, 11], 15),
        box([-8, 12, -4], [16, 1, 8], 8),
        ...sides.map((s) => box([s * 6 - 1, 8, -6], [2, 5.3, 12], 1)),
        box([-2, 6, -6], [4, 4, 1], 9),
        box([-0.5, 7, -6.2], [1, 2, 1], 1),
      ],
      "base",
    ),
  ],
  {
    lid: {
      rotation: {
        "0": [0, 0, 0],
        "0.5": [0, 0, 0],
        "1.3": [-100, 0, 0],
        "3": [-100, 0, 0],
        "3.7": [0, 0, 0],
      },
    },
  },
);

const crystal = sample(
  "crystal",
  "Amethyst",
  "Orbit",
  [
    bone(
      "gem",
      [0, 12, 0],
      Array.from({ length: 9 }, (_, i) => {
        const r = 5 - Math.abs(4 - i);
        return box([-r, 3 + 2 * i, -r], [r * 2, 2, r * 2], i === 4 ? 2 : i % 2 ? 10 : 11);
      }),
    ),
    bone(
      "satellites",
      [0, 12, 0],
      sides.flatMap((s) => [
        box([s * 8 - 1, 10, -1], [2, 4, 2], 2),
        box([-1, 11, s * 8 - 1], [2, 2, 2], 9),
      ]),
    ),
  ],
  {
    gem: { position: hover, rotation: spin },
    satellites: { rotation: [15, "-180*q.anim_time", 0] },
  },
);

const chair = sample(
  "chair",
  "Reading chair",
  "Turntable",
  [
    bone(
      "frame",
      [0, 0, 0],
      [
        ...sides.flatMap((s) => [
          box([s * 6 - 1, 0, 4], [2, 20, 2], 15),
          box([s * 6 - 1, 0, -6], [2, 11, 2], 15),
          box([s * 6 - 1.5, 11, -6], [3, 1, 12], 8),
        ]),
        box([-6, 5, -6], [12, 2, 12], 8),
        box([-5, 7, -6], [10, 2, 10], 12),
        box([-5, 9, 3], [10, 10, 3], 12),
        box([-7, 19, 4], [14, 2, 2], 8),
        box([-4, 9, 1], [8, 5, 2], 0),
        box([-3, 11, 0.8], [6, 1, 1], 9),
      ],
    ),
  ],
  { frame: { rotation: spin } },
);

const sword = sample(
  "sword",
  "Tide blade",
  "Inspect",
  [
    bone(
      "blade",
      [0, 13, 0],
      [
        box([-1, 1, -1], [2, 7, 2], 15),
        box([-2, 0, -1.5], [4, 2, 3], 9),
        box([-6, 8, -1], [12, 2, 2], 0),
        box([-2, 10, -0.5], [4, 13, 1], 13),
        box([-1, 10, -0.7], [2, 14, 1.4], 12),
        box([-0.5, 24, -0.5], [1, 2, 1], 2),
        box([-2, 7, -1.5], [4, 4, 3], 9),
        box([-1, 8, -2], [2, 2, 4], 2),
        ...sides.map((s) => box([s * 6 - 1, 9, -1], [2, 3, 2], 9)),
      ],
    ),
  ],
  { blade: { position: hover, rotation: [0, "40*math.sin(90*q.anim_time)", -20] } },
);

const scout = sample(
  "scout",
  "Sky scout",
  "Look around",
  [
    bone(
      "body",
      [0, 9, 0],
      [
        box([-4, 8, -2], [8, 10, 4], 12),
        box([-4, 9, -2.2], [8, 2, 4.4], 15),
        box([-1, 9, -2.5], [2, 2, 1], 9),
        box([-4, 16, -3], [8, 2, 6], 14),
        ...sides.flatMap((s) => [
          box([s * 2 - 1.8, 0, -2], [3.6, 8, 4], 1),
          box([s * 5.5 - 1.5, 8, -2], [3, 9, 4], 5),
        ]),
      ],
    ),
    bone(
      "head",
      [0, 18, 0],
      [
        box([-4, 18, -4], [8, 8, 8], 4),
        box([-4, 23, -4.3], [8, 3, 8], 15),
        ...sides.map((s) => box([s * 2 - 0.5, 20, -4.2], [1, 2, 1], 1)),
      ],
      "body",
    ),
    bone(
      "hat",
      [0, 25, 0],
      [
        box([-6, 24, -6], [12, 1, 12], 8),
        box([-4, 25, -4], [8, 4, 8], 8),
        box([-4, 25, -4.2], [8, 1, 8.4], 14),
        box([3, 26, -4.4], [1, 5, 1], 2),
      ],
      "head",
    ),
    bone("cape", [0, 17, 2], [box([-4, 3, 2], [8, 14, 1], 14)], "body"),
  ],
  {
    head: { rotation: [0, "40*math.sin(q.anim_time * 90)", 0] },
    cape: { rotation: ["24 + 12*math.sin(q.anim_time*180)", 0, 0] },
  },
);

export const gallery = { pip: example, dragon, golem, chest, crystal, chair, sword, scout };
export type ExampleId = keyof typeof gallery;
