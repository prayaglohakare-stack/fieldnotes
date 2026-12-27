import { TimelineWorkspace } from "@/components/timeline/TimelineWorkspace";

export default async function TimelinePage({
  params
}: {
  params: Promise<{ owner: string; repo: string }>;
}) {
  const { owner, repo } = await params;
  return <TimelineWorkspace owner={decodeURIComponent(owner)} repo={decodeURIComponent(repo)} />;
}
