import { TimeMachineWorkspace } from "@/components/timemachine/TimeMachineWorkspace";

export default async function TimeMachinePage({
  params
}: {
  params: Promise<{ owner: string; repo: string }>;
}) {
  const { owner, repo } = await params;
  return <TimeMachineWorkspace owner={decodeURIComponent(owner)} repo={decodeURIComponent(repo)} />;
}
