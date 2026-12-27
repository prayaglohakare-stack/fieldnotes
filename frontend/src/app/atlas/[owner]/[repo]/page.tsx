import { AtlasWorkspace } from "@/components/atlas/AtlasWorkspace";

export default async function AtlasPage({
  params
}: {
  params: Promise<{ owner: string; repo: string }>;
}) {
  const { owner, repo } = await params;
  return <AtlasWorkspace owner={decodeURIComponent(owner)} repo={decodeURIComponent(repo)} />;
}
