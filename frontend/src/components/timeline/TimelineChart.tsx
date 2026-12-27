"use client";

import { useEffect, useRef } from "react";
import * as d3 from "d3";
import type { MilestoneItem, TimelineBucket } from "@/lib/types";

interface TimelineChartProps {
  buckets: TimelineBucket[];
  milestones: MilestoneItem[];
  onBrushRange: (range: [Date, Date] | null) => void;
}

export function TimelineChart({
  buckets,
  milestones,
  onBrushRange
}: TimelineChartProps) {
  const svgRef = useRef<SVGSVGElement | null>(null);
  const brushCbRef = useRef(onBrushRange);
  brushCbRef.current = onBrushRange;

  useEffect(() => {
    const svgEl = svgRef.current;
    if (!svgEl || buckets.length === 0) return;

    const width = 960;
    const height = 360;
    const margin = { top: 40, right: 66, bottom: 44, left: 52 };
    const innerW = width - margin.left - margin.right;
    const innerH = height - margin.top - margin.bottom;

    const parsed = buckets.map((b) => ({
      ...b,
      date: new Date(b.startAt)
    }));

    const svg = d3.select(svgEl);
    svg.selectAll("*").remove();

    const g = svg.append("g").attr("transform", `translate(${margin.left},${margin.top})`);

    const xExtent = d3.extent(parsed, (d) => d.date) as [Date, Date];
    const x = d3
      .scaleTime()
      .domain([d3.timeDay.offset(xExtent[0], -10), d3.timeDay.offset(xExtent[1], 24)])
      .range([0, innerW]);

    const yCount = d3
      .scaleLinear()
      .domain([0, Math.max(1, d3.max(parsed, (d) => d.commitCount) ?? 1)])
      .nice()
      .range([innerH, 0]);

    const yCum = d3
      .scaleLinear()
      .domain([0, Math.max(1, d3.max(parsed, (d) => d.cumulativeCommits) ?? 1)])
      .nice()
      .range([innerH, 0]);

    // Horizontal grid hairlines
    g.append("g")
      .call(
        d3
          .axisLeft(yCount)
          .ticks(4)
          .tickSize(-innerW)
          .tickFormat(() => "")
      )
      .call((sel) => sel.select(".domain").remove())
      .call((sel) =>
        sel.selectAll("line").attr("stroke", "#222931").attr("stroke-dasharray", "2 4")
      );

    // Stem bars for real commits per bucket (quiet zero periods stay flat!)
    const barW = Math.max(3, Math.min(18, innerW / Math.max(1, parsed.length) - 2));
    g.selectAll(".commit-bar")
      .data(parsed)
      .enter()
      .append("rect")
      .attr("class", "commit-bar")
      .attr("x", (d) => x(d.date) - barW / 2)
      .attr("y", (d) => yCount(d.commitCount))
      .attr("width", barW)
      .attr("height", (d) => Math.max(0, innerH - yCount(d.commitCount)))
      .attr("fill", "#5ca49a")
      .attr("fill-opacity", 0.72)
      .append("title")
      .text(
        (d) =>
          `${d.bucketKey}: ${d.commitCount} commits, ${d.uniqueAuthors} active author(s)`
      );

    // Cumulative commit curve in brass
    const line = d3
      .line<(typeof parsed)[number]>()
      .x((d) => x(d.date))
      .y((d) => yCum(d.cumulativeCommits))
      .curve(d3.curveMonotoneX);

    g.append("path")
      .datum(parsed)
      .attr("fill", "none")
      .attr("stroke", "#c89b54")
      .attr("stroke-width", 2)
      .attr("d", line);

    // Milestone release markers
    milestones.forEach((m) => {
      const md = new Date(m.occurredAt);
      if (md < x.domain()[0] || md > x.domain()[1]) return;
      const mx = x(md);
      const mg = g.append("g").attr("transform", `translate(${mx},0)`);
      mg.append("line")
        .attr("y1", -10)
        .attr("y2", innerH)
        .attr("stroke", "#c89b54")
        .attr("stroke-opacity", 0.35)
        .attr("stroke-dasharray", "3 3");
      mg.append("circle")
        .attr("cy", -10)
        .attr("r", 3.5)
        .attr("fill", "#ddb36d")
        .append("title")
        .text(`Release ${m.tagName}: ${m.title}`);
    });

    // Axes
    g.append("g")
      .attr("transform", `translate(0,${innerH})`)
      .call(d3.axisBottom(x).ticks(7))
      .call((sel) => sel.select(".domain").attr("stroke", "#2b333c"))
      .call((sel) => sel.selectAll("line").attr("stroke", "#2b333c"))
      .call((sel) =>
        sel
          .selectAll("text")
          .attr("fill", "#9ba3ab")
          .attr("font-family", "var(--font-ibm-plex-mono), monospace")
          .attr("font-size", "10px")
      );

    g.append("g")
      .call(d3.axisLeft(yCount).ticks(4))
      .call((sel) => sel.select(".domain").remove())
      .call((sel) => sel.selectAll("line").remove())
      .call((sel) =>
        sel
          .selectAll("text")
          .attr("fill", "#7bc0b6")
          .attr("font-family", "var(--font-ibm-plex-mono), monospace")
          .attr("font-size", "10px")
      );

    g.append("g")
      .attr("transform", `translate(${innerW},0)`)
      .call(d3.axisRight(yCum).ticks(4))
      .call((sel) => sel.select(".domain").remove())
      .call((sel) => sel.selectAll("line").remove())
      .call((sel) =>
        sel
          .selectAll("text")
          .attr("fill", "#ddb36d")
          .attr("font-family", "var(--font-ibm-plex-mono), monospace")
          .attr("font-size", "10px")
      );

    // Interactive D3 time brush
    const brush = d3
      .brushX<unknown>()
      .extent([
        [0, 0],
        [innerW, innerH]
      ])
      .on("end", (event: d3.D3BrushEvent<unknown>) => {
        if (!event.selection) {
          brushCbRef.current(null);
          return;
        }
        const [x0, x1] = event.selection as [number, number];
        brushCbRef.current([x.invert(x0), x.invert(x1)]);
      });

    const brushGroup = g.append("g").attr("class", "timeline-brush").call(brush);
    brushGroup
      .selectAll(".selection")
      .attr("fill", "#c89b54")
      .attr("fill-opacity", 0.14)
      .attr("stroke", "#c89b54")
      .attr("stroke-opacity", 0.75);
  }, [buckets, milestones]);

  return (
    <div className="w-full overflow-x-auto border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-4">
      <svg
        ref={svgRef}
        viewBox="0 0 960 360"
        className="h-auto w-full min-w-[600px]"
        role="img"
        aria-label="Commit cadence histogram and cumulative trajectory with interactive brush"
      />
    </div>
  );
}
