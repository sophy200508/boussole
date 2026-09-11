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
      <body className="antialiased">{children}</body>
    </html>
  );
}
