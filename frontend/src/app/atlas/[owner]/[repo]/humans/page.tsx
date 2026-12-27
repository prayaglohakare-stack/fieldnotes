import { HumansWorkspace } from "@/components/humans/HumansWorkspace";

export default async function HumansPage({
  params
}: {
  params: Promise<{ owner: string; repo: string }>;
}) {
  const { owner, repo } = await params;
  return <HumansWorkspace owner={decodeURIComponent(owner)} repo={decodeURIComponent(repo)} />;
}
