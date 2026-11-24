"""Build a local index of exports from the reopened native VP project."""
from pathlib import Path
import xml.etree.ElementTree as E
import html,sys
out=Path(sys.argv[1]);root=E.parse(out/'model.xml').getroot()
parts=['<!doctype html><html lang="ru"><meta charset="utf-8"><title>SeasonPlan diagrams</title>',
'<style>body{font:16px Arial,sans-serif;margin:2rem;background:#f5f7fa;color:#182c40}main{display:grid;grid-template-columns:repeat(auto-fit,minmax(420px,1fr));gap:1rem}article{padding:1rem;background:white;border:1px solid #ccd5df;border-radius:8px}img{width:100%;height:330px;object-fit:contain}a{color:#135a9c}h2{font-size:18px}</style>',
'<h1>SeasonPlan: 23 native diagrams</h1><p><a href="SeasonPlan.vpp">Open the single Visual Paradigm project</a> · <a href="README.md">Scope and verification</a> · <a href="validation.json">Validation receipt</a></p>',
'<p>These previews were exported from the saved project by a second Visual Paradigm CE process. Click SVG to zoom. Diagram elements are editable in the .vpp project.</p><main>']
for d in sorted(root.findall('diagram'),key=lambda d:d.get('id')):
    key=html.escape(d.get('id'));name=html.escape(d.get('name'))
    parts.append(f'<article><h2>{name}</h2><p>{html.escape(d.get("view"))} · <a href="previews/{key}.svg">SVG</a> · <a href="previews/{key}.png">PNG</a></p><a href="previews/{key}.svg"><img loading="lazy" src="previews/{key}.png" alt="{name}"></a></article>')
parts.append('</main></html>')
(out/'index.html').write_text('\n'.join(parts),encoding='utf-8')
