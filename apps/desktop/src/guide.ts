// Single source of text for the in-app "How to connect" guide (pt-BR and en).
// The README steps are written from this by hand, so keep the two in agreement.

export type Lang = "pt" | "en";
export type PhoneKind = "iphone" | "android";

/** Icon keys are language independent; GuideDialog maps them to lucide icons. */
export type GuideIcon =
  | "smartphone" | "wifi" | "usb" | "scan" | "download" | "clock" | "shield"
  | "camera" | "network" | "bell" | "battery" | "developer" | "trust";

export type LinkKey = "sideloadly" | "ipa" | "apk" | "appleDevices" | "itunes";

/**
 * Every URL the guide can open. Must stay in sync with OPEN_URL_ALLOWLIST in
 * src-tauri/src/lib.rs: Rust refuses anything not listed there.
 */
export const GUIDE_LINKS: Record<LinkKey, string> = {
  sideloadly: "https://sideloadly.io/",
  ipa: "https://github.com/orbssexp/phonecam/releases/latest",
  apk: "https://github.com/orbssexp/phonecam/releases/latest",
  appleDevices: "https://apps.microsoft.com/detail/9np83lwlpz9k",
  itunes: "https://www.apple.com/itunes/",
};

/** A compact card in a flow: icon, short label, optional muted hint, optional link buttons. */
export interface Step {
  icon: GuideIcon;
  label: string;
  hint?: string;
  links?: LinkKey[];
}
/** An icon chip. `or` marks "alternative to the previous chip". `hint` is a tooltip only. */
export interface Chip {
  icon: GuideIcon;
  label: string;
  hint?: string;
  or?: boolean;
}
export interface PhoneGuide {
  requirements: { title: string; chips: Chip[] };
  install: { title: string; steps: Step[] };
  connect: { title: string; steps: Step[] };
  permissions: { title: string; chips: Chip[] };
}
export interface Guide {
  title: string;
  pcNote: string;
  iphone: PhoneGuide;
  android: PhoneGuide;
  comingSoon: string;
  dontShowAgain: string;
  close: string;
  /** Between two alternative chips. */
  or: string;
  linkLabels: Record<LinkKey, string>;
  /** Button label. */
  open: string;
}

/** Flipped to true when the first .apk is published. */
export const ANDROID_AVAILABLE = false;

export function pickLang(navigatorLanguage: string | undefined): Lang {
  return navigatorLanguage?.trim().toLowerCase().startsWith("pt") ? "pt" : "en";
}

const pt: Guide = {
  title: "Como conectar o celular",
  pcNote: "No computador: Windows 10 ou 11, 64 bits.",
  or: "ou",
  linkLabels: {
    sideloadly: "Sideloadly",
    ipa: "PhoneCam.ipa",
    apk: "PhoneCam.apk",
    appleDevices: "Apple Devices",
    itunes: "iTunes",
  },
  iphone: {
    requirements: {
      title: "O que você precisa",
      chips: [
        { icon: "smartphone", label: "iOS 16+" },
        { icon: "wifi", label: "Mesmo Wi-Fi" },
        { icon: "usb", label: "Cabo", or: true },
      ],
    },
    install: {
      title: "Instalar",
      steps: [
        { icon: "scan", label: "Sem app: câmera", hint: "Aponte a câmera do iPhone para o QR" },
        { icon: "download", label: "App PhoneCam", hint: "Melhor qualidade, via Sideloadly", links: ["sideloadly", "ipa"] },
        { icon: "clock", label: "Renovar em 7 dias", hint: "Conta Apple grátis: instale de novo" },
        { icon: "usb", label: "Para o cabo", hint: "Instale um dos dois no computador", links: ["appleDevices", "itunes"] },
      ],
    },
    connect: {
      title: "Conectar",
      steps: [
        { icon: "smartphone", label: "Abrir o app", hint: "Ou o link amarelo da câmera" },
        { icon: "scan", label: "Ler o QR", hint: "Ele aparece no computador" },
        { icon: "trust", label: "Cabo: Confiar", hint: "Desbloqueie e toque em Confiar" },
      ],
    },
    permissions: {
      title: "O que o iPhone vai pedir",
      chips: [
        { icon: "camera", label: "Câmera", hint: "Para enviar o vídeo ao computador." },
        { icon: "network", label: "Rede Local", hint: "Para o iPhone achar o computador." },
        {
          icon: "trust",
          label: "Confiar no app",
          hint: "App do Sideloadly: confie no seu e-mail em Ajustes, VPN e Gerenciamento de Dispositivos.",
        },
        {
          icon: "developer",
          label: "Modo Desenvolvedor",
          hint: "Se o iPhone pedir, ligue em Privacidade e Segurança.",
        },
      ],
    },
  },
  android: {
    requirements: {
      title: "O que você precisa",
      chips: [
        { icon: "smartphone", label: "Android 8+" },
        { icon: "wifi", label: "Mesmo Wi-Fi" },
        { icon: "usb", label: "Cabo + tethering", or: true },
      ],
    },
    install: {
      title: "Instalar",
      steps: [
        { icon: "download", label: "Baixar o .apk", hint: "Na página de versões", links: ["apk"] },
        { icon: "shield", label: "Permitir o arquivo", hint: "Instalar apps desconhecidos, só pro navegador" },
        { icon: "usb", label: "Tethering USB", hint: "Para o cabo, ligue nos ajustes" },
      ],
    },
    connect: {
      title: "Conectar",
      steps: [
        { icon: "smartphone", label: "Abrir o app" },
        { icon: "scan", label: "Ler o QR", hint: "Ele aparece no computador" },
      ],
    },
    permissions: {
      title: "O que o Android vai pedir",
      chips: [
        { icon: "camera", label: "Câmera", hint: "Para enviar o vídeo ao computador." },
        { icon: "bell", label: "Notificações", hint: "Android 13+: o aviso que mantém o PhoneCam funcionando." },
        { icon: "download", label: "Apps desconhecidos", hint: "Só quando atualizar o app por dentro dele." },
        { icon: "battery", label: "Bateria livre", hint: "Ligue só se o celular cortar a imagem com a tela apagada." },
      ],
    },
  },
  comingSoon: "O app para Android ainda não saiu.",
  dontShowAgain: "Não mostrar de novo",
  close: "Fechar",
  open: "Como conectar",
};

const en: Guide = {
  title: "How to connect your phone",
  pcNote: "On the computer: Windows 10 or 11, 64-bit.",
  or: "or",
  linkLabels: {
    sideloadly: "Sideloadly",
    ipa: "PhoneCam.ipa",
    apk: "PhoneCam.apk",
    appleDevices: "Apple Devices",
    itunes: "iTunes",
  },
  iphone: {
    requirements: {
      title: "What you need",
      chips: [
        { icon: "smartphone", label: "iOS 16+" },
        { icon: "wifi", label: "Same Wi-Fi" },
        { icon: "usb", label: "Cable", or: true },
      ],
    },
    install: {
      title: "Install",
      steps: [
        { icon: "scan", label: "No app: camera", hint: "Point the iPhone camera at the QR" },
        { icon: "download", label: "PhoneCam app", hint: "Best quality, via Sideloadly", links: ["sideloadly", "ipa"] },
        { icon: "clock", label: "Renew every 7 days", hint: "Free Apple ID: install it again" },
        { icon: "usb", label: "For the cable", hint: "Install one of these on the computer", links: ["appleDevices", "itunes"] },
      ],
    },
    connect: {
      title: "Connect",
      steps: [
        { icon: "smartphone", label: "Open the app", hint: "Or the yellow camera link" },
        { icon: "scan", label: "Scan the QR", hint: "It shows on the computer" },
        { icon: "trust", label: "Cable: Trust", hint: "Unlock and tap Trust" },
      ],
    },
    permissions: {
      title: "What the iPhone will ask for",
      chips: [
        { icon: "camera", label: "Camera", hint: "To send the video to the computer." },
        { icon: "network", label: "Local Network", hint: "So the iPhone can find the computer." },
        {
          icon: "trust",
          label: "Trust the app",
          hint: "Sideloadly app: trust your email in Settings, VPN & Device Management.",
        },
        {
          icon: "developer",
          label: "Developer Mode",
          hint: "If the iPhone asks, turn it on in Privacy & Security.",
        },
      ],
    },
  },
  android: {
    requirements: {
      title: "What you need",
      chips: [
        { icon: "smartphone", label: "Android 8+" },
        { icon: "wifi", label: "Same Wi-Fi" },
        { icon: "usb", label: "Cable + tethering", or: true },
      ],
    },
    install: {
      title: "Install",
      steps: [
        { icon: "download", label: "Get the .apk", hint: "From the releases page", links: ["apk"] },
        { icon: "shield", label: "Allow the file", hint: "Install unknown apps, for your browser only" },
        { icon: "usb", label: "USB tethering", hint: "For the cable, turn it on in settings" },
      ],
    },
    connect: {
      title: "Connect",
      steps: [
        { icon: "smartphone", label: "Open the app" },
        { icon: "scan", label: "Scan the QR", hint: "It shows on the computer" },
      ],
    },
    permissions: {
      title: "What Android will ask for",
      chips: [
        { icon: "camera", label: "Camera", hint: "To send the video to the computer." },
        { icon: "bell", label: "Notifications", hint: "Android 13+: the notice that keeps PhoneCam running." },
        { icon: "download", label: "Unknown apps", hint: "Only when you update the app from inside it." },
        { icon: "battery", label: "Battery unrestricted", hint: "Only if the phone cuts the video when the screen is off." },
      ],
    },
  },
  comingSoon: "The Android app is not out yet.",
  dontShowAgain: "Don't show again",
  close: "Close",
  open: "How to connect",
};

export const GUIDE: Record<Lang, Guide> = { pt, en };
