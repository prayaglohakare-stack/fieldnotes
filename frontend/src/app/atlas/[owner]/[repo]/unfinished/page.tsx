import { UnfinishedWorkspace } from "@/components/unfinished/UnfinishedWorkspace";

export default async function UnfinishedPage({
  params
}: {
  params: Promise<{ owner: string; repo: string }>;
}) {
  const { owner, repo } = await params;
  return <UnfinishedWorkspace owner={decodeURIComponent(owner)} repo={decodeURIComponent(repo)} />;
}
