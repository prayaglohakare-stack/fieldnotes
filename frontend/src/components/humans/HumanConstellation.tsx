"use client";

import { useEffect, useRef } from "react";
import * as d3 from "d3";
import type { ContributorEdge, ContributorItem } from "@/lib/types";

interface HumanConstellationProps {
  contributors: ContributorItem[];
  edges: ContributorEdge[];
  selectedLogin: string | null;
  onSelect: (login: string) => void;
}

export function HumanConstellation({
  contributors,
  edges,
  selectedLogin,
  onSelect
}: HumanConstellationProps) {
  const svgRef = useRef<SVGSVGElement | null>(null);
  const onSelectRef = useRef(onSelect);
  onSelectRef.current = onSelect;

  useEffect(() => {
    const svgEl = svgRef.current;
    if (!svgEl || contributors.length === 0) return;

    const width = 680;
    const height = 420;
    const svg = d3.select(svgEl);
    svg.selectAll("*").remove();

    const maxCommits = Math.max(
      1,
      d3.max(contributors, (c) => c.commitCount || c.githubContributions) ?? 1
    );
    const radiusScale = d3.scaleSqrt().domain([1, maxCommits]).range([10, 30]);

    type SimNode = d3.SimulationNodeDatum & { data: ContributorItem; r: number };
    type SimLink = d3.SimulationLinkDatum<SimNode> & { weight: number };

    const nodes: SimNode[] = contributors.map((c) => ({
      id: c.login,
      data: c,
      r: radiusScale(Math.max(1, c.commitCount || c.githubContributions))
    }));
    const nodeById = new Map(nodes.map((n) => [n.data.login, n]));
    const links: SimLink[] = edges
      .filter((e) => nodeById.has(e.source) && nodeById.has(e.target))
      .map((e) => ({
        source: nodeById.get(e.source)!,
        target: nodeById.get(e.target)!,
        weight: e.weight
      }));

    // Subtle concentric observatory reticle
    const bg = svg.append("g");
    [85, 145, 200].forEach((r) => {
      bg.append("circle")
        .attr("cx", width / 2)
        .attr("cy", height / 2)
        .attr("r", r)
        .attr("fill", "none")
        .attr("stroke", "#222931")
        .attr("stroke-dasharray", r === 200 ? "3 5" : null);
    });

    const linkSel = svg
      .append("g")
      .selectAll("line")
      .data(links)
      .enter()
      .append("line")
      .attr("stroke", (d) => {
        const s = (d.source as SimNode).data.login;
        const t = (d.target as SimNode).data.login;
        return selectedLogin && (s === selectedLogin || t === selectedLogin)
          ? "#c89b54"
          : "#5ca49a";
      })
      .attr("stroke-opacity", (d) => {
        if (!selectedLogin) return 0.48;
        const s = (d.source as SimNode).data.login;
        const t = (d.target as SimNode).data.login;
        return s === selectedLogin || t === selectedLogin ? 0.9 : 0.1;
      })
      .attr("stroke-width", (d) => Math.min(4.5, 1 + Math.log1p(d.weight)));

    const nodeGroup = svg
      .append("g")
      .selectAll("g")
      .data(nodes)
      .enter()
      .append("g")
      .style("cursor", "pointer")
      .on("click", (_, d) => onSelectRef.current(d.data.login));

    nodeGroup
      .append("circle")
      .attr("r", (d) => d.r + 5)
      .attr("fill", "none")
      .attr("stroke", "#ddb36d")
      .attr("stroke-width", 1.8)
      .attr("stroke-opacity", (d) => (selectedLogin === d.data.login ? 0.95 : 0));

    nodeGroup
      .append("circle")
      .attr("r", (d) => d.r)
      .attr("fill", (d) =>
        selectedLogin === d.data.login ? "#9b7a43" : "#274744"
      )
      .attr("stroke", (d) =>
        selectedLogin === d.data.login ? "#ddb36d" : "#5ca49a"
      )
      .attr("stroke-width", 1.4);

    nodeGroup
      .append("text")
      .attr("y", (d) => d.r + 15)
      .attr("text-anchor", "middle")
      .attr("fill", (d) =>
        selectedLogin === d.data.login ? "#e8e3d5" : "#9ba3ab"
      )
      .attr("font-family", "var(--font-ibm-plex-mono), monospace")
      .attr("font-size", "11px")
      .text((d) => d.data.login);

    const sim = d3
      .forceSimulation(nodes)
      .force(
        "link",
        d3
          .forceLink<SimNode, SimLink>(links)
          .id((d) => d.data.login)
          .distance((d) => Math.max(85, 175 - d.weight * 12))
      )
      .force("charge", d3.forceManyBody().strength(-340))
      .force("center", d3.forceCenter(width / 2, height / 2))
      .force("collision", d3.forceCollide<SimNode>().radius((d) => d.r + 22));

    sim.stop();
    for (let i = 0; i < 160; i++) sim.tick();

    const clamp = (v: number, min: number, max: number) => Math.max(min, Math.min(max, v));
    linkSel
      .attr("x1", (d) => clamp((d.source as SimNode).x ?? width / 2, 48, width - 48))
      .attr("y1", (d) => clamp((d.source as SimNode).y ?? height / 2, 44, height - 44))
      .attr("x2", (d) => clamp((d.target as SimNode).x ?? width / 2, 48, width - 48))
      .attr("y2", (d) => clamp((d.target as SimNode).y ?? height / 2, 44, height - 44));

    nodeGroup.attr(
      "transform",
      (d) =>
        `translate(${clamp(d.x ?? width / 2, 48, width - 48)},${clamp(d.y ?? height / 2, 44, height - 44)})`
    );

    return () => {
      sim.stop();
    };
  }, [contributors, edges, selectedLogin]);

  return (
    <div className="border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-3">
      <svg
        ref={svgRef}
        viewBox="0 0 680 420"
        className="h-auto w-full"
        role="img"
        aria-label="Contributor constellation network showing shared collaboration edges"
      />
    </div>
  );
}
