import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "Boussole · Contrôle parental",
  description: "Votre espace parental : temps de navigation, règles, routines et rapports.",
  icons: {
    icon: "/favicon.svg",
    shortcut: "/favicon.svg",
  },
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="fr">
      {/* 0.8 : installable sur l’écran d’accueil (obligatoire sur iPhone pour recevoir les notifications).
          Le manifeste est derrière Cloudflare Access : il doit être demandé avec les cookies de session. */}
      <head>
        <link rel="manifest" href="/manifest.webmanifest" crossOrigin="use-credentials" />
        <link rel="apple-touch-icon" href="/icons/apple-touch-icon.png" />
        <meta name="apple-mobile-web-app-capable" content="yes" />
        <meta name="mobile-web-app-capable" content="yes" />
        <meta name="apple-mobile-web-app-title" content="Boussole" />
        <meta name="apple-mobile-web-app-status-bar-style" content="default" />
        <meta name="theme-color" content="#103a39" />
      </head>
      <body className="antialiased">{children}</body>
    </html>
  );
}
