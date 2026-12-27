import { ReportWorkspace } from "@/components/report/ReportWorkspace";

export default async function ReportPage({
  params
}: {
  params: Promise<{ owner: string; repo: string }>;
}) {
  const { owner, repo } = await params;
  return <ReportWorkspace owner={decodeURIComponent(owner)} repo={decodeURIComponent(repo)} />;
}
