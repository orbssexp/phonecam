// Thin IPC layer. Rust owns all state; the UI only reads AppState and sends patches.
import { invoke } from "@tauri-apps/api/core";
import { listen, type UnlistenFn } from "@tauri-apps/api/event";

export type ConnState = "idle" | "connecting" | "live" | "paused" | "reconnecting";
export type PauseReason = "call" | "background" | "locked" | "unknown";
export type PathKind = "lan" | "usb";
export type Profile = "economy" | "balanced" | "smooth" | "quality";
export type DecoderKind = "auto" | "cuda" | "cpu";
export type Rotation = 0 | 90 | 180 | 270;

export interface Lens {
  id: string;
  label: string;
}

export interface Settings {
  lens: string | null;
  profile: Profile;
  zoom: number;
  torch: boolean;
  mirror: boolean;
  decoder: DecoderKind;
  rotation: 0 | 90 | 180 | 270;
  guide_seen: boolean;
}

export type SettingsPatch = Partial<Settings>;

export interface AppState {
  phoneUrl: string;
  qrSvg: string; // qrcode crate, SVG string
  conn: ConnState;
  pauseReason: PauseReason | null;
  path: PathKind | null;
  rttMs: number | null;
  battery: number | null;
  charging: boolean | null;
  decoderName: string | null;
  /** Where the stream comes from; null while idle. "usb" is reserved. */
  source?: "native" | "web" | "usb" | null;
  /** Received video bitrate, kbit/s (native source; 0 when unknown). */
  bitrateKbps?: number;
  /** Estimated queuing delay of the stream, ms (native source). */
  delayMs?: number | null;
  fps: number;
  width: number;
  height: number;
  srcWidth?: number | null;
  srcHeight?: number | null;
  srcFps?: number | null;
  phoneWidth?: number | null;
  phoneHeight?: number | null;
  phoneFps?: number | null;
  lenses: Lens[];
  zoomMin: number;
  zoomMax: number;
  torchAvailable: boolean;
  settings: Settings;
  updateVersion?: string | null;
  updateProgress?: number | null;
}

const hasTauri = (): boolean =>
  typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;

function normalizeState(s: AppState): AppState {
  return {
    ...s,
    srcWidth: s.srcWidth ?? null,
    srcHeight: s.srcHeight ?? null,
    srcFps: s.srcFps ?? null,
    source: s.source ?? null,
    bitrateKbps: s.bitrateKbps ?? 0,
    delayMs: s.delayMs ?? null,
    phoneWidth: s.phoneWidth ?? null,
    phoneHeight: s.phoneHeight ?? null,
    phoneFps: s.phoneFps ?? null,
    updateVersion: s.updateVersion ?? null,
    updateProgress: s.updateProgress ?? null,
    settings: {
      ...s.settings,
      rotation: (s.settings?.rotation ?? 0) as 0 | 90 | 180 | 270,
    },
  };
}

// ---- Mock backend for `npm run dev` outside Tauri. ----
const QR_PLACEHOLDER =
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 21 21" shape-rendering="crispEdges">' +
  '<rect width="21" height="21" fill="#ffffff"/>' +
  '<rect x="2" y="2" width="5" height="5" fill="#000"/><rect x="14" y="2" width="5" height="5" fill="#000"/>' +
  '<rect x="2" y="14" width="5" height="5" fill="#000"/><rect x="9" y="9" width="3" height="3" fill="#000"/>' +
  '<rect x="4" y="4" width="1" height="1" fill="#fff"/><rect x="15" y="4" width="1" height="1" fill="#fff"/>' +
  '<rect x="4" y="16" width="1" height="1" fill="#fff"/>' +
  "</svg>";

let mockState: AppState = {
  phoneUrl: "https://phonecam-eta.vercel.app/?room=mock",
  qrSvg: QR_PLACEHOLDER,
  conn: "idle",
  pauseReason: null,
  path: null,
  rttMs: null,
  battery: null,
  charging: null,
  decoderName: null,
  source: null,
  bitrateKbps: 0,
  delayMs: null,
  fps: 0,
  width: 0,
  height: 0,
  srcWidth: null,
  srcHeight: null,
  srcFps: null,
  phoneWidth: null,
  phoneHeight: null,
  phoneFps: null,
  lenses: [
    { id: "back-wide", label: "Back Wide" },
    { id: "back-main", label: "Back Main" },
    { id: "front", label: "Front" },
  ],
  zoomMin: 1,
  zoomMax: 10,
  torchAvailable: true,
  settings: {
    lens: "back-main",
    profile: "balanced",
    zoom: 1,
    torch: false,
    mirror: false,
    decoder: "auto",
    rotation: 0,
    guide_seen: false,
  },
};

const mockListeners = new Set<(s: AppState) => void>();
const mockEmit = () => mockListeners.forEach((cb) => cb(mockState));

// ---- Public wrappers ----
export function getState(): Promise<AppState> {
  if (!hasTauri()) return Promise.resolve(normalizeState(mockState));
  return invoke<AppState>("get_state").then(normalizeState);
}

/** Opens an allowlisted guide link in the default browser (window.open outside Tauri). */
export function openUrl(url: string): Promise<void> {
  if (!hasTauri()) {
    if (typeof window !== "undefined") window.open(url, "_blank", "noopener,noreferrer");
    return Promise.resolve();
  }
  return invoke<void>("open_url", { url });
}

export function setSettings(patch: SettingsPatch): Promise<AppState> {
  if (!hasTauri()) {
    mockState = normalizeState({ ...mockState, settings: { ...mockState.settings, ...patch } });
    mockEmit();
    return Promise.resolve(mockState);
  }
  return invoke<AppState>("set_settings", { patch }).then(normalizeState);
}

export function newPairing(): Promise<AppState> {
  if (!hasTauri()) {
    mockState = normalizeState({
      ...mockState,
      conn: "connecting",
      phoneUrl: `https://phonecam-eta.vercel.app/?room=${Math.random().toString(36).slice(2, 8)}`,
    });
    mockEmit();
    return Promise.resolve(mockState);
  }
  return invoke<AppState>("new_pairing").then(normalizeState);
}

/** Base64 JPEG (max width 640), or null when no frame is available. */
export function getPreview(): Promise<string | null> {
  if (!hasTauri()) return Promise.resolve(null);
  return invoke<string | null>("get_preview");
}

/** Download, install and relaunch. Resolves only on failure (the process exits on success). */
export function installUpdate(): Promise<void> {
  if (!hasTauri()) return Promise.resolve();
  return invoke<void>("install_update");
}

export function onState(cb: (s: AppState) => void): Promise<UnlistenFn> {
  if (!hasTauri()) {
    mockListeners.add(cb);
    return Promise.resolve(() => {
      mockListeners.delete(cb);
    });
  }
  return listen<AppState>("state", (e) => cb(normalizeState(e.payload)));
}
