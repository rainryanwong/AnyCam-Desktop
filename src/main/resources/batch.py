"""Desktop batch adapter for AnyCam v1.2. Full exports use the upstream runners."""
import base64
import sys
import traceback
from dataclasses import replace
from functools import lru_cache
from pathlib import Path

sys.path.insert(0, sys.argv[1])
from PIL import Image
import numpy as np
import torch
from anycam import cli
from anycam.engines import arri

raw, dcp = map(Path, sys.argv[2:4])
device = sys.argv[4]
dev = cli.resolve_device(device)
parser = cli.build_parser()
frame = cli.load_raw(raw, half_size=False)


@lru_cache(maxsize=1)
def full_frame(level):
    return replace(frame, cam_rgb=cli.denoise_np(frame.cam_rgb, level, dev))


@lru_cache(maxsize=2)
def small_frame(level):
    source = full_frame(level)
    rgb = source.cam_rgb
    height, width = rgb.shape[:2]
    scale = min(1, 896 / max(height, width))
    size = (max(1, round(width * scale)), max(1, round(height * scale)))
    channels = [Image.fromarray(rgb[:, :, i]).resize(size, Image.Resampling.BOX) for i in range(3)]
    return replace(source, cam_rgb=np.stack([np.asarray(c) for c in channels], axis=-1))


@lru_cache(maxsize=1)
def arri_base(level, ev):
    # Only the browse preview is split at LogC3. Saved files go through run_arri.
    f = small_frame(level)
    src = cli.DcpProfile(dcp)
    white, _ = src.white_of_neutral(f.neutral)
    matrix, hsm, encoded = src.to_scene_params(white)
    rgb = arri.as_t(f.cam_rgb.reshape(-1, 3), dev)
    pp = torch.clamp(rgb @ arri.as_t(matrix, dev).T.contiguous(), min=0)
    if hsm is not None:
        pp = arri.apply_hsm_t(pp, arri.as_t(hsm, dev), encoded)
    transform = arri.XYZ_TO_AWG3 @ arri.cat_bradford(arri.XYZ_D50, arri.XYZ_D65) @ arri.PROPHOTO_TO_XYZ
    lc = arri.logc3_t((pp * arri.exposure(f, src, ev)) @ arri.as_t(transform, dev).T.contiguous())
    root = arri.arri_dir(None)
    return lc, arri.cube_t(root / "LUTs" / arri.DISPLAYS["sdr"], dev), root


def render(mode, dest, argv):
    args = parser.parse_args([argv[0], "--raw", str(raw), "--dcp", str(dcp), "--device", device, *argv[1:]])
    small = mode == "preview"
    f = small_frame(args.denoise) if small else full_frame(args.denoise)
    if small and args.engine == "arri":
        lc, display, root = arri_base(args.denoise, args.ev)
        if args.look:
            lc = arri.apply_cube_t(lc, arri.cube_t(arri.find_look(root, args.look), dev))
        d = arri.apply_cube_t(lc, display)
        out = arri.srgb_oetf_t(torch.clamp(d, 0, 1) ** 2.4).cpu().numpy().reshape(f.cam_rgb.shape)
        out = cli.orient_np(out, f.flip)
        desc = f"look={args.look or 'standard'} SDR preview"
    else:
        out, desc, _ = cli.RUNNERS[args.engine](args, f, dev)
    if not small and args.engine == "arri" and args.display == "hdr":
        cli.save_png16_cicp(out, Path(dest), primaries=12, transfer=16)
    else:
        cli.save_output(out, Path(dest))
    return f"{args.engine} {desc} | device={cli.device_name(dev)}"


for line in sys.stdin:
    try:
        mode, dest, *argv = [base64.b64decode(v).decode() for v in line.rstrip("\r\n").split("\t")]
        with torch.no_grad():
            message = render(mode, dest, argv)
        status = "OK"
    except (Exception, SystemExit):
        status, message = "ERROR", traceback.format_exc()
    print(status + "\t" + base64.b64encode(message.encode()).decode(), flush=True)
