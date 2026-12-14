// Single source of text for the in-app "How to connect" guide (pt-BR and en).
// The README steps are written from this by hand, so keep the two in agreement.

export type Lang = "pt" | "en";
export type PhoneKind = "iphone" | "android";
/** One sentence per step. */
export interface GuideBlock {
  title: string;
  steps: string[];
}
export interface PhoneGuide {
  requirements: GuideBlock;
  install: GuideBlock;
  connect: GuideBlock;
  permissions: GuideBlock;
}
export interface Guide {
  title: string;
  pcNote: string;
  iphone: PhoneGuide;
  android: PhoneGuide;
  comingSoon: string;
  dontShowAgain: string;
  close: string;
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
  iphone: {
    requirements: {
      title: "O que você precisa",
      steps: [
        "Um iPhone com iOS 16 ou mais novo.",
        "O iPhone e o computador no mesmo Wi-Fi, ou o cabo de carregar.",
      ],
    },
    install: {
      title: "Instalar",
      steps: [
        "O jeito mais fácil não instala nada: abra a câmera do iPhone e aponte para o QR code.",
        "Para a melhor qualidade, instale o app PhoneCam pelo Sideloadly (arquivo PhoneCam.ipa).",
        "Com uma conta Apple grátis, o app para de abrir depois de 7 dias; é só instalar de novo.",
        "Para usar o cabo, instale o iTunes ou o Apple Devices no computador.",
      ],
    },
    connect: {
      title: "Conectar",
      steps: [
        "Abra o app (ou o link amarelo que aparece na câmera do iPhone).",
        "Aponte para o QR code que aparece no computador.",
        "Se for usar o cabo, desbloqueie o iPhone e toque em Confiar.",
      ],
    },
    permissions: {
      title: "O que o iPhone vai pedir",
      steps: [
        "Câmera: para enviar o vídeo ao computador.",
        "Rede Local: para o iPhone achar o computador.",
        "No app instalado pelo Sideloadly: confie no seu e-mail em Ajustes, VPN e Gerenciamento de Dispositivos.",
        "Se o iPhone pedir, ligue o Modo de Desenvolvedor em Privacidade e Segurança.",
      ],
    },
  },
  android: {
    requirements: {
      title: "O que você precisa",
      steps: [
        "Um celular Android 8.0 ou mais novo.",
        "O celular e o computador no mesmo Wi-Fi, ou o cabo com a Conexão USB (tethering) ligada.",
      ],
    },
    install: {
      title: "Instalar",
      steps: [
        "Baixe o arquivo .apk na página de versões do PhoneCam.",
        "Permita a opção Instalar apps desconhecidos para o navegador e abra o arquivo.",
        "Para usar o cabo, ligue o Tethering USB nos ajustes do celular.",
      ],
    },
    connect: {
      title: "Conectar",
      steps: [
        "Abra o app PhoneCam no celular.",
        "Aponte para o QR code que aparece no computador.",
      ],
    },
    permissions: {
      title: "O que o Android vai pedir",
      steps: [
        "Câmera: para enviar o vídeo ao computador.",
        "Notificações, no Android 13 ou mais novo: o aviso que mantém o PhoneCam funcionando.",
        "Instalar apps desconhecidos: só quando atualizar o app por dentro dele.",
        "Bateria sem restrição: ligue só se o celular cortar a imagem com a tela apagada.",
      ],
    },
  },
  comingSoon: "O app para Android ainda não saiu. Quando sair, o passo a passo aparece aqui.",
  dontShowAgain: "Não mostrar de novo",
  close: "Fechar",
  open: "Como conectar",
};

const en: Guide = {
  title: "How to connect your phone",
  pcNote: "On the computer: Windows 10 or 11, 64-bit.",
  iphone: {
    requirements: {
      title: "What you need",
      steps: [
        "An iPhone with iOS 16 or newer.",
        "The iPhone and the computer on the same Wi-Fi, or the charging cable.",
      ],
    },
    install: {
      title: "Install",
      steps: [
        "The easy way installs nothing: open the iPhone camera and point it at the QR code.",
        "For the best quality, install the PhoneCam app with Sideloadly (the PhoneCam.ipa file).",
        "With a free Apple ID the app stops opening after 7 days; just install it again.",
        "To use the cable, install iTunes or Apple Devices on the computer.",
      ],
    },
    connect: {
      title: "Connect",
      steps: [
        "Open the app (or the yellow link the iPhone camera shows).",
        "Point it at the QR code shown on the computer.",
        "If you use the cable, unlock the iPhone and tap Trust.",
      ],
    },
    permissions: {
      title: "What the iPhone will ask for",
      steps: [
        "Camera: to send the video to the computer.",
        "Local Network: so the iPhone can find the computer.",
        "For the app installed with Sideloadly: trust your email in Settings, VPN & Device Management.",
        "If the iPhone asks, turn on Developer Mode in Privacy & Security.",
      ],
    },
  },
  android: {
    requirements: {
      title: "What you need",
      steps: [
        "An Android phone with Android 8.0 or newer.",
        "The phone and the computer on the same Wi-Fi, or the cable with USB tethering on.",
      ],
    },
    install: {
      title: "Install",
      steps: [
        "Download the .apk file from the PhoneCam releases page.",
        "Allow Install unknown apps for your browser, then open the file.",
        "To use the cable, turn on USB tethering in the phone settings.",
      ],
    },
    connect: {
      title: "Connect",
      steps: [
        "Open the PhoneCam app on the phone.",
        "Point it at the QR code shown on the computer.",
      ],
    },
    permissions: {
      title: "What Android will ask for",
      steps: [
        "Camera: to send the video to the computer.",
        "Notifications, on Android 13 or newer: the notice that keeps PhoneCam running.",
        "Install unknown apps: only when you update the app from inside it.",
        "Battery unrestricted: turn it on only if the phone cuts the video when the screen is off.",
      ],
    },
  },
  comingSoon: "The Android app is not out yet. The steps will show up here when it is.",
  dontShowAgain: "Don't show again",
  close: "Close",
  open: "How to connect",
};

export const GUIDE: Record<Lang, Guide> = { pt, en };
