import type { Frame } from "./scene";
export { Viewer, Studio } from "../build/browser/viewer.js";

export interface Model {
  variant(doc: string, index: number): void;
  follow(enabled: boolean): void;
  options(): string;
  meshAliases(): string;
  itemBone(slot: string, firstPerson: boolean): string;
  bindings(): string;
  compose(doc: string, index: number, parent: string): void;
  materials(): string;
  texture(alias: string, width: number, height: number, mask: string): void;
  scene(): string;
  actor(resources: string): void;
  sample(time: number, speed: number, inputs: Record<string, number>): Frame;
  select(geometry: string, pattern: string): string;
  animate(body: string): number;
  evaluate(source: string, time: number): number;
  setup(): string;
  equip(scripts: string): void;
  exportBlock(geometry: string): string;
  exportItem(geometry: string, rotation: string, fitting: string): string;
  exportParts(geometry: string): string;
  blockSources(geometry: string): string;
}
