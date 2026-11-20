import { env } from "cloudflare:workers";
import { headers } from "next/headers";
import { redirect } from "next/navigation";
import { accessIdentity, type AccessEnvironment } from "@/lib/access-auth";

// Identité du parent. Deux hébergements, choisis à la compilation (vite.config.ts) :
// - « sites » : ChatGPT Sites authentifie le parent et transmet les en-têtes
//   oai-authenticated-user-* ;
// - « cloudflare » : Cloudflare Access authentifie le parent ; seul son jeton
//   signé est accepté et les en-têtes oai-* sont ignorés, car n’importe qui
//   pourrait les envoyer à un service qui n’est pas derrière ChatGPT Sites.
// Le nom du fichier et de ses fonctions est conservé pour ne pas modifier les
// routes ni leurs vérifications.

export type ChatGPTUser = {
  userId: string;
  displayName: string;
  email: string;
  fullName: string | null;
};

const USER_ID_HEADER = "oai-authenticated-user-id";
const USER_EMAIL_HEADER = "oai-authenticated-user-email";
const USER_FULL_NAME_HEADER = "oai-authenticated-user-full-name";
const USER_FULL_NAME_ENCODING_HEADER =
  "oai-authenticated-user-full-name-encoding";
const PERCENT_ENCODED_UTF8 = "percent-encoded-utf-8";
const SIGN_IN_PATH = "/signin-with-chatgpt";
const SIGN_OUT_PATH = "/signout-with-chatgpt";
const CALLBACK_PATH = "/callback";

export async function getChatGPTUser(): Promise<ChatGPTUser | null> {
  const requestHeaders = await headers();
  // Une seule des deux fonctions est livrée : l’autre est retirée à la compilation
  // (contrôlé par scripts/cloudflare.mjs pour la version Cloudflare).
  return __BOUSSOLE_HOSTING__ === "sites"
    ? sitesUser(requestHeaders)
    : accessUser(requestHeaders);
}

async function accessUser(requestHeaders: Headers): Promise<ChatGPTUser | null> {
  const outcome = await accessIdentity(
    requestHeaders,
    env as unknown as AccessEnvironment,
  );
  if (!outcome.ok) return null;
  const { ownerId, email } = outcome.identity;
  return { userId: ownerId, displayName: email, email, fullName: null };
}

function sitesUser(requestHeaders: Headers): ChatGPTUser | null {
  const userId = requestHeaders.get(USER_ID_HEADER);
  const email = requestHeaders.get(USER_EMAIL_HEADER);
  if (!userId || !email) return null;

  const encodedFullName = requestHeaders.get(USER_FULL_NAME_HEADER);
  const fullName =
    encodedFullName &&
    requestHeaders.get(USER_FULL_NAME_ENCODING_HEADER) === PERCENT_ENCODED_UTF8
      ? safeDecodeURIComponent(encodedFullName)
      : null;

  return {
    userId,
    displayName: fullName ?? email,
    email,
    fullName,
  };
}

export async function requireChatGPTUser(
  returnTo: string,
): Promise<ChatGPTUser> {
  const user = await getChatGPTUser();
  if (user) return user;

  // Hors ChatGPT Sites, la page de connexion /signin-with-chatgpt n’existe pas.
  if (__BOUSSOLE_HOSTING__ === "sites") {
    redirect(chatGPTSignInPath(returnTo));
  } else {
    throw new Error("Accès parent non vérifié.");
  }
}

export function chatGPTSignInPath(returnTo: string): string {
  const safeReturnTo = safeRelativeReturnPath(returnTo);
  return `${SIGN_IN_PATH}?return_to=${encodeURIComponent(safeReturnTo)}`;
}

export function chatGPTSignOutPath(returnTo = "/"): string {
  const safeReturnTo = safeRelativeReturnPath(returnTo);
  return `${SIGN_OUT_PATH}?return_to=${encodeURIComponent(safeReturnTo)}`;
}

function safeRelativeReturnPath(value: string): string {
  if (!value.startsWith("/") || value.startsWith("//")) return "/";

  let url: URL;
  try {
    url = new URL(value, "https://app.local");
  } catch {
    return "/";
  }
  if (url.origin !== "https://app.local") return "/";
  if (isReservedAuthPath(url.pathname)) return "/";

  return `${url.pathname}${url.search}${url.hash}`;
}

function isReservedAuthPath(pathname: string): boolean {
  return (
    pathname === SIGN_IN_PATH ||
    pathname === SIGN_OUT_PATH ||
    pathname === CALLBACK_PATH
  );
}

function safeDecodeURIComponent(value: string): string | null {
  try {
    return decodeURIComponent(value);
  } catch {
    return null;
  }
}
