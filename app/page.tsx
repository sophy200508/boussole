import { requireChatGPTUser } from './chatgpt-auth';
import FamilyApp from './family-app';
export const dynamic = 'force-dynamic';
export default async function Home() {
  await requireChatGPTUser('/');
  return <FamilyApp />;
}
