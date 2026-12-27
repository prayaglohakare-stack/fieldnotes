"use client";

import { useEffect, useRef, useState } from "react";
import * as THREE from "three";
import { OrbitControls } from "three/examples/jsm/controls/OrbitControls.js";
import type { District, DistrictEdge } from "@/lib/types";
import { getDistrictPalette } from "./atlas-helpers";
import { AtlasFallbackSvg } from "./AtlasFallbackSvg";

export interface AtlasDiffOverlay {
  addedDistricts: Set<string>;
  removedDistricts: Set<string>;
  modifiedDistricts: Set<string>;
  addedEdges: Set<string>;
  removedEdges: Set<string>;
}

interface AtlasCanvasProps {
  districts: District[];
  edges: DistrictEdge[];
  selectedKey: string | null;
  onSelect: (districtKey: string) => void;
  resetTrigger?: number;
  diffOverlay?: AtlasDiffOverlay | null;
}

interface TooltipState {
  district: District;
  x: number;
  y: number;
}

function makeLabelSprite(text: string, subtext: string, isSelected: boolean): THREE.Sprite {
  const canvas = document.createElement("canvas");
  const w = 360;
  const h = 88;
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext("2d");
  if (ctx) {
    ctx.clearRect(0, 0, w, h);
    ctx.fillStyle = isSelected ? "rgba(23,27,32,0.92)" : "rgba(16,19,22,0.78)";
    ctx.strokeStyle = isSelected ? "rgba(200,155,84,0.85)" : "rgba(43,51,60,0.9)";
    ctx.lineWidth = 2;
    ctx.fillRect(10, 10, w - 20, h - 20);
    ctx.strokeRect(10, 10, w - 20, h - 20);

    ctx.fillStyle = isSelected ? "#e8e3d5" : "#d4cfc2";
    ctx.font = "600 22px system-ui, -apple-system, sans-serif";
    ctx.textAlign = "center";
    ctx.textBaseline = "middle";
    const truncated = text.length > 22 ? text.slice(0, 21) + "…" : text;
    ctx.fillText(truncated, w / 2, 36);

    ctx.fillStyle = "#9ba3ab";
    ctx.font = "400 17px ui-monospace, SFMono-Regular, monospace";
    ctx.fillText(subtext, w / 2, 62);
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.needsUpdate = true;
  const mat = new THREE.SpriteMaterial({
    map: tex,
    transparent: true,
    depthWrite: false
  });
  const sprite = new THREE.Sprite(mat);
  sprite.scale.set(3.05, 0.74, 1);
  return sprite;
}

export function AtlasCanvas({
  districts,
  edges,
  selectedKey,
  onSelect,
  resetTrigger = 0,
  diffOverlay = null
}: AtlasCanvasProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const [webglUnavailable, setWebglUnavailable] = useState(false);
  const [tooltip, setTooltip] = useState<TooltipState | null>(null);
  const controlsRef = useRef<OrbitControls | null>(null);
  const cameraRef = useRef<THREE.PerspectiveCamera | null>(null);

  const selectedRef = useRef<string | null>(selectedKey);
  selectedRef.current = selectedKey;
  const onSelectRef = useRef(onSelect);
  onSelectRef.current = onSelect;

  const districtMeshesRef = useRef<Map<string, THREE.Mesh[]>>(new Map());
  const collarMeshesRef = useRef<Map<string, THREE.Mesh>>(new Map());
  const edgeObjectsRef = useRef<
    Array<{
      source: string;
      target: string;
      line: THREE.Line;
      pulse: THREE.Mesh;
      curve: THREE.QuadraticBezierCurve3;
      phase: number;
    }>
  >([]);

  useEffect(() => {
    if (resetTrigger > 0 && cameraRef.current && controlsRef.current) {
      cameraRef.current.position.set(0, 24, 34);
      controlsRef.current.target.set(0, 0.5, 0);
      controlsRef.current.update();
    }
  }, [resetTrigger]);

  // Update visual selection state smoothly without rebuilding the scene
  useEffect(() => {
    const active = selectedKey;
    collarMeshesRef.current.forEach((collar, key) => {
      const mat = collar.material as THREE.MeshBasicMaterial;
      const isActive = key === active;
      mat.opacity = isActive ? 0.95 : 0.0;
      collar.scale.setScalar(isActive ? 1.06 : 1.0);
    });

    districtMeshesRef.current.forEach((meshes, key) => {
      const isRelated =
        !active ||
        key === active ||
        edgeObjectsRef.current.some(
          (e) => (e.source === active && e.target === key) || (e.target === active && e.source === key)
        );
      meshes.forEach((m) => {
        const mat = m.material as THREE.MeshStandardMaterial;
        mat.opacity = isRelated ? 1.0 : 0.42;
        mat.transparent = !isRelated;
      });
    });

    edgeObjectsRef.current.forEach((e) => {
      const mat = e.line.material as THREE.LineBasicMaterial;
      const pulseMat = e.pulse.material as THREE.MeshBasicMaterial;
      const connected = !active || e.source === active || e.target === active;
      mat.color.set(
        connected && active
          ? e.source === active
            ? "#ddb36d"
            : "#7bc0b6"
          : "#5ca49a"
      );
      mat.opacity = active ? (connected ? 0.92 : 0.1) : 0.56;
      pulseMat.opacity = active ? (connected ? 0.95 : 0.0) : 0.5;
    });
  }, [selectedKey]);

  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;

    let renderer: THREE.WebGLRenderer;
    try {
      renderer = new THREE.WebGLRenderer({
        antialias: true,
        alpha: false,
        preserveDrawingBuffer: true,
        powerPreference: "default"
      });
    } catch {
      setWebglUnavailable(true);
      return;
    }

    const onContextLost = (ev: Event) => {
      ev.preventDefault();
      setWebglUnavailable(true);
    };
    renderer.domElement.addEventListener("webglcontextlost", onContextLost);

    const prefersReducedMotion =
      typeof window !== "undefined" &&
      window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;

    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.setSize(container.clientWidth, container.clientHeight);
    renderer.setClearColor(0x101316, 1);
    renderer.shadowMap.enabled = true;
    renderer.shadowMap.type = THREE.PCFSoftShadowMap;
    container.innerHTML = "";
    container.appendChild(renderer.domElement);
    renderer.domElement.setAttribute("role", "img");
    renderer.domElement.setAttribute(
      "aria-label",
      "Interactive 3D atlas of repository districts and dependency pathways. Use the Directory Index toggle for full keyboard navigation."
    );

    const scene = new THREE.Scene();
    scene.fog = new THREE.FogExp2(0x101316, 0.0155);

    const camera = new THREE.PerspectiveCamera(
      39,
      Math.max(1, container.clientWidth) / Math.max(1, container.clientHeight),
      0.5,
      200
    );
    camera.position.set(0, 24, 34);
    cameraRef.current = camera;

    const controls = new OrbitControls(camera, renderer.domElement);
    controls.enableDamping = true;
    controls.dampingFactor = 0.065;
    controls.target.set(0, 0.5, 0);
    controls.minDistance = 8;
    controls.maxDistance = 64;
    controls.maxPolarAngle = Math.PI / 2.15;
    controlsRef.current = controls;

    // Atmospheric observatory lighting
    const hemi = new THREE.HemisphereLight(0xa4bad0, 0x151a20, 0.92);
    scene.add(hemi);

    const keyLight = new THREE.DirectionalLight(0xf3dfc0, 1.35);
    keyLight.position.set(16, 26, 14);
    keyLight.castShadow = true;
    keyLight.shadow.mapSize.set(1024, 1024);
    keyLight.shadow.camera.near = 2;
    keyLight.shadow.camera.far = 70;
    const d = 22;
    keyLight.shadow.camera.left = -d;
    keyLight.shadow.camera.right = d;
    keyLight.shadow.camera.top = d;
    keyLight.shadow.camera.bottom = -d;
    scene.add(keyLight);

    const rimLight = new THREE.DirectionalLight(0x5ca49a, 0.52);
    rimLight.position.set(-18, 12, -16);
    scene.add(rimLight);

    // Drafting table floor disc
    const floor = new THREE.Mesh(
      new THREE.CircleGeometry(21, 96),
      new THREE.MeshStandardMaterial({
        color: 0x13171b,
        roughness: 0.94,
        metalness: 0.08
      })
    );
    floor.rotation.x = -Math.PI / 2;
    floor.position.y = -0.02;
    floor.receiveShadow = true;
    scene.add(floor);

    // Concentric survey rings matching CartographicLayoutEngine strata
    const ringSpecs = [
      { r: 5.4, color: 0x35504c, opacity: 0.65 },
      { r: 10.6, color: 0x5c4c33, opacity: 0.48 },
      { r: 14.4, color: 0x2b333c, opacity: 0.72 },
      { r: 18.0, color: 0xc89b54, opacity: 0.25 }
    ];
    ringSpecs.forEach(({ r, color, opacity }) => {
      const pts: THREE.Vector3[] = [];
      for (let i = 0; i <= 128; i++) {
        const a = (i / 128) * Math.PI * 2;
        pts.push(new THREE.Vector3(Math.cos(a) * r, 0.01, Math.sin(a) * r));
      }
      const line = new THREE.Line(
        new THREE.BufferGeometry().setFromPoints(pts),
        new THREE.LineBasicMaterial({ color, transparent: true, opacity })
      );
      scene.add(line);
    });

    // Cardinal meridian lines & compass degree ticks
    const tickMat = new THREE.LineBasicMaterial({ color: 0x2a323b, transparent: true, opacity: 0.65 });
    for (let i = 0; i < 4; i++) {
      const a = (i * Math.PI) / 4;
      const g = new THREE.BufferGeometry().setFromPoints([
        new THREE.Vector3(Math.cos(a) * 18.4, 0.01, Math.sin(a) * 18.4),
        new THREE.Vector3(-Math.cos(a) * 18.4, 0.01, -Math.sin(a) * 18.4)
      ]);
      scene.add(new THREE.Line(g, tickMat));
    }
    const compassMat = new THREE.LineBasicMaterial({ color: 0xc89b54, transparent: true, opacity: 0.4 });
    for (let deg = 0; deg < 360; deg += 15) {
      const a = (deg * Math.PI) / 180;
      const inner = deg % 45 === 0 ? 17.3 : 17.75;
      const g = new THREE.BufferGeometry().setFromPoints([
        new THREE.Vector3(Math.cos(a) * inner, 0.02, Math.sin(a) * inner),
        new THREE.Vector3(Math.cos(a) * 18.2, 0.02, Math.sin(a) * 18.2)
      ]);
      scene.add(new THREE.Line(g, compassMat));
    }

    // Build district terraced mesas
    const pickTargets: THREE.Mesh[] = [];
    const byKey = new Map<string, District>();
    districtMeshesRef.current.clear();
    collarMeshesRef.current.clear();

    const labelLimit = 22;
    const degreeByKey = new Map<string, number>();
    edges.forEach((e) => {
      degreeByKey.set(e.source, (degreeByKey.get(e.source) ?? 0) + e.weight);
      degreeByKey.set(e.target, (degreeByKey.get(e.target) ?? 0) + e.weight);
    });
    const topLabelKeys = new Set(
      [...districts]
        .sort((a, b) => (b.fileCount + (degreeByKey.get(b.districtKey) ?? 0)) - (a.fileCount + (degreeByKey.get(a.districtKey) ?? 0)))
        .slice(0, labelLimit)
        .map((d) => d.districtKey)
    );
    const animatePulses = !prefersReducedMotion && edges.length <= 60;

    districts.forEach((d) => {
      byKey.set(d.districtKey, d);
      const pal = getDistrictPalette(d.districtKind);
      const baseRadius = Math.max(0.85, d.radius);
      const height = Math.max(0.55, d.elevation);

      const group = new THREE.Group();
      group.position.set(d.posX, 0, d.posZ);

      // Plinth pad
      const plinth = new THREE.Mesh(
        new THREE.CylinderGeometry(baseRadius * 1.04, baseRadius * 1.12, 0.16, 8),
        new THREE.MeshStandardMaterial({
          color: 0x1b2127,
          roughness: 0.82,
          metalness: 0.25
        })
      );
      plinth.position.y = 0.08;
      plinth.receiveShadow = true;
      group.add(plinth);

      // Main topographic prism
      const isAdded = diffOverlay?.addedDistricts.has(d.districtKey) ?? false;
      const isRemoved = diffOverlay?.removedDistricts.has(d.districtKey) ?? false;
      const isModified = diffOverlay?.modifiedDistricts.has(d.districtKey) ?? false;
      const bodyColor = isAdded ? "#33756d" : isRemoved ? "#6e3228" : isModified ? "#6e552e" : pal.bodyHex;
      const topColor = isAdded ? "#66bfb4" : isRemoved ? "#c8604b" : isModified ? "#ddb36d" : pal.topHex;

      const body = new THREE.Mesh(
        new THREE.CylinderGeometry(baseRadius * 0.88, baseRadius * 0.96, height, 8),
        new THREE.MeshStandardMaterial({
          color: bodyColor,
          roughness: 0.62,
          metalness: 0.18,
          transparent: isRemoved,
          opacity: isRemoved ? 0.45 : 1.0
        })
      );
      body.position.y = 0.16 + height / 2;
      body.castShadow = true;
      body.receiveShadow = true;
      body.userData = { districtKey: d.districtKey };
      group.add(body);
      pickTargets.push(body);

      // Upper terrace cap
      const capHeight = Math.max(0.16, Math.min(0.45, height * 0.18));
      const cap = new THREE.Mesh(
        new THREE.CylinderGeometry(baseRadius * 0.68, baseRadius * 0.82, capHeight, 8),
        new THREE.MeshStandardMaterial({
          color: topColor,
          emissive: isAdded ? "#285e57" : isRemoved ? "#52211a" : pal.emissiveHex,
          emissiveIntensity: isAdded || isModified ? 0.55 : 0.35,
          roughness: 0.45,
          metalness: 0.22,
          transparent: isRemoved,
          opacity: isRemoved ? 0.48 : 1.0
        })
      );
      cap.position.y = 0.16 + height + capHeight / 2;
      cap.castShadow = true;
      cap.userData = { districtKey: d.districtKey };
      group.add(cap);
      pickTargets.push(cap);

      districtMeshesRef.current.set(d.districtKey, [plinth, body, cap]);

      // Brass selection collar
      const collar = new THREE.Mesh(
        new THREE.RingGeometry(baseRadius * 1.18, baseRadius * 1.32, 36),
        new THREE.MeshBasicMaterial({
          color: 0xddb36d,
          side: THREE.DoubleSide,
          transparent: true,
          opacity: selectedRef.current === d.districtKey ? 0.95 : 0.0
        })
      );
      collar.rotation.x = -Math.PI / 2;
      collar.position.y = 0.05;
      group.add(collar);
      collarMeshesRef.current.set(d.districtKey, collar);

      // Cinnabar beacon for districts with ATTENTION signals
      if (d.attentionSignalCount > 0) {
        const stem = new THREE.Mesh(
          new THREE.CylinderGeometry(0.03, 0.03, 0.9, 8),
          new THREE.MeshBasicMaterial({ color: 0xc8604b })
        );
        stem.position.y = 0.16 + height + capHeight + 0.45;
        group.add(stem);

        const beacon = new THREE.Mesh(
          new THREE.SphereGeometry(0.16, 12, 12),
          new THREE.MeshBasicMaterial({ color: 0xdf7b66 })
        );
        beacon.position.y = 0.16 + height + capHeight + 0.95;
        group.add(beacon);
      }

      // LOD labels: prioritize top districts by mass+coupling, selected, or active signal (keeps large monorepos legible at 60fps)
      if (topLabelKeys.has(d.districtKey) || selectedRef.current === d.districtKey || d.attentionSignalCount > 0) {
        const sprite = makeLabelSprite(
          d.districtKey,
          `${d.fileCount} ${d.fileCount === 1 ? "file" : "files"}`,
          selectedRef.current === d.districtKey
        );
        sprite.position.y = 0.16 + height + capHeight + (d.attentionSignalCount > 0 ? 1.85 : 0.95);
        group.add(sprite);
      }

      scene.add(group);
    });

    // Build real dependency Bezier arcs
    edgeObjectsRef.current = [];
    edges.forEach((edge, idx) => {
      const s = byKey.get(edge.source);
      const t = byKey.get(edge.target);
      if (!s || !t) return;
      const start = new THREE.Vector3(s.posX, 0.35 + s.elevation, s.posZ);
      const end = new THREE.Vector3(t.posX, 0.35 + t.elevation, t.posZ);
      const dist = start.distanceTo(end);
      const mid = start.clone().lerp(end, 0.5);
      mid.y += Math.max(1.8, dist * 0.28);

      const curve = new THREE.QuadraticBezierCurve3(start, mid, end);
      const geo = new THREE.BufferGeometry().setFromPoints(curve.getPoints(32));
      const edgeKey = `${edge.source}->${edge.target}`;
      const edgeAdded = diffOverlay?.addedEdges.has(edgeKey) ?? false;
      const edgeRemoved = diffOverlay?.removedEdges.has(edgeKey) ?? false;
      const mat = new THREE.LineBasicMaterial({
        color: edgeAdded ? 0x7bc0b6 : edgeRemoved ? 0xc8604b : 0x5ca49a,
        transparent: true,
        opacity: edgeAdded ? 0.95 : edgeRemoved ? 0.72 : 0.56
      });
      const line = new THREE.Line(geo, mat);
      scene.add(line);

      const pulse = new THREE.Mesh(
        new THREE.SphereGeometry(0.11, 10, 10),
        new THREE.MeshBasicMaterial({
          color: 0x7bc0b6,
          transparent: true,
          opacity: 0.5
        })
      );
      scene.add(pulse);

      edgeObjectsRef.current.push({
        source: edge.source,
        target: edge.target,
        line,
        pulse,
        curve,
        phase: (idx * 0.27) % 1
      });
    });

    // Raycasting hover & click selection
    const raycaster = new THREE.Raycaster();
    const pointer = new THREE.Vector2();
    let hoveredKey: string | null = null;
    let downX = 0;
    let downY = 0;

    function handlePointerMove(ev: PointerEvent) {
      const rect = renderer.domElement.getBoundingClientRect();
      pointer.x = ((ev.clientX - rect.left) / rect.width) * 2 - 1;
      pointer.y = -((ev.clientY - rect.top) / rect.height) * 2 + 1;
      raycaster.setFromCamera(pointer, camera);
      const hits = raycaster.intersectObjects(pickTargets, false);
      if (hits.length > 0) {
        const key = hits[0].object.userData.districtKey as string;
        hoveredKey = key;
        renderer.domElement.style.cursor = "pointer";
        const d = byKey.get(key);
        if (d) {
          setTooltip({
            district: d,
            x: ev.clientX - rect.left,
            y: ev.clientY - rect.top
          });
        }
      } else {
        hoveredKey = null;
        renderer.domElement.style.cursor = "grab";
        setTooltip(null);
      }
    }

    function handlePointerDown(ev: PointerEvent) {
      downX = ev.clientX;
      downY = ev.clientY;
    }

    function handlePointerUp(ev: PointerEvent) {
      const moved = Math.hypot(ev.clientX - downX, ev.clientY - downY);
      if (moved > 6) return; // User orbited camera rather than clicking
      if (hoveredKey) {
        onSelectRef.current(hoveredKey);
      }
    }

    renderer.domElement.addEventListener("pointermove", handlePointerMove);
    renderer.domElement.addEventListener("pointerdown", handlePointerDown);
    renderer.domElement.addEventListener("pointerup", handlePointerUp);

    function handleResize() {
      if (!container) return;
      const w = Math.max(1, container.clientWidth);
      const h = Math.max(1, container.clientHeight);
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
      renderer.setSize(w, h);
    }
    const resizeObserver = new ResizeObserver(handleResize);
    resizeObserver.observe(container);

    let rafId = 0;
    const clock = new THREE.Clock();
    const tmpPos = new THREE.Vector3();

    // Render initial frame immediately so first paint never flashes blank
    controls.update();
    renderer.render(scene, camera);

    function animate() {
      rafId = requestAnimationFrame(animate);
      const t = clock.getElapsedTime();
      if (animatePulses) {
        edgeObjectsRef.current.forEach((e) => {
          const u = (e.phase + t * 0.14) % 1;
          e.curve.getPoint(u, tmpPos);
          e.pulse.position.copy(tmpPos);
        });
      }
      controls.update();
      renderer.render(scene, camera);
    }
    animate();

    return () => {
      cancelAnimationFrame(rafId);
      resizeObserver.disconnect();
      renderer.domElement.removeEventListener("webglcontextlost", onContextLost);
      renderer.domElement.removeEventListener("pointermove", handlePointerMove);
      renderer.domElement.removeEventListener("pointerdown", handlePointerDown);
      renderer.domElement.removeEventListener("pointerup", handlePointerUp);
      controls.dispose();
      // Dispose GPU geometries, materials, and canvas textures to prevent WebGL leaks on era switches
      scene.traverse((obj) => {
        const mesh = obj as THREE.Mesh;
        mesh.geometry?.dispose?.();
        const mat = mesh.material;
        if (Array.isArray(mat)) {
          mat.forEach((m) => m.dispose());
        } else if (mat) {
          const tex = (mat as THREE.SpriteMaterial).map;
          tex?.dispose?.();
          mat.dispose();
        }
      });
      renderer.dispose();
    };
  }, [districts, edges, diffOverlay]);

  if (webglUnavailable) {
    return (
      <AtlasFallbackSvg
        districts={districts}
        edges={edges}
        selectedKey={selectedKey}
        onSelect={onSelect}
        note="WebGL is unavailable in this browser context; displaying the interactive 2D cartographic projection."
      />
    );
  }

  return (
    <div className="relative h-full w-full overflow-hidden bg-[var(--canvas-obsidian)]">
      <div ref={containerRef} className="h-full w-full" />
      {tooltip && (
        <div
          className="pointer-events-none absolute z-20 border border-[var(--rule-brass-muted)] bg-[rgba(16,19,22,0.95)] px-3 py-2 shadow-lg"
          style={{
            left: Math.min(tooltip.x + 14, (containerRef.current?.clientWidth ?? 600) - 210),
            top: Math.max(tooltip.y - 54, 12)
          }}
        >
          <p className="font-mono text-xs text-[var(--ink-parchment)]">
            {tooltip.district.districtKey}
          </p>
          <p className="mt-0.5 text-[11px] text-[var(--ink-pewter)]">
            {tooltip.district.fileCount} files, {tooltip.district.primaryLanguage ?? "Mixed"}
          </p>
        </div>
      )}
    </div>
  );
}
