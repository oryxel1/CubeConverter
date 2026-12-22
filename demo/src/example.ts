// The atlas is a strip of solid swatches. Each cube takes one swatch on all six sides.
const colors = ["#ffa230", "#273450", "#77f5e1", "#ef6448", "#fff0ca", "#597294"];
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
              "1": [0, 0, 130],
              "1.5": [0, 0, 95],
              "2": [0, 0, 130],
              "3": [0, 0, 0],
            },
          },
        },
      }),
    },
  ],
};
