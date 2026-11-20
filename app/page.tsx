import { chatGPTSignInPath, getChatGPTUser, requireChatGPTUser } from './chatgpt-auth';
import FamilyApp from './family-app';

export const dynamic = 'force-dynamic';

export default async function Home() {
  if (__BOUSSOLE_HOSTING__ === 'sites') {
    await requireChatGPTUser('/');
    return <FamilyApp signInHref={chatGPTSignInPath('/')} />;
  }
  // Hébergement Cloudflare : sans jeton Cloudflare Access valide, rien n’est affiché.
  if (!(await getChatGPTUser())) return <AccessGate />;
  // Recharger la page suffit : Cloudflare Access redemande alors la connexion.
  return <FamilyApp signInHref="/" />;
}

function AccessGate() {
  return (
    <main className="workspace">
      <div className="page-heading">
        <div>
          <div className="eyebrow">BOUSSOLE / FAMILLE</div>
          <h1>Accès parent non vérifié</h1>
          <p>Cet espace ne s’ouvre qu’après la connexion parent Cloudflare Access. Aucune donnée familiale n’est affichée.</p>
        </div>
      </div>
      <div className="error-banner" role="alert">
        <strong>Si vous êtes le parent : vérifiez que la protection Cloudflare Access est activée pour ce service et que ses deux réglages sont enregistrés, puis rechargez la page.</strong>
        <a href="/">Recharger</a>
      </div>
    </main>
  );
}
