#!/usr/bin/env python3
"""
Start the v6c runs on the VM (sr_train/PLAN_V6C.md), detached, all three on the one GPU:
the app's v6 sizes (full 64, medium 48, lite 32; 10 convs, 3 frames) re-distilled from v7
(f64c24_fin 10k, folded to SRVGGBurst) with v6b's data and degradations
(05_burst_rep_x4.yml). The teacher sees the whole burst (`train.teacher_burst`); the
LR decays on a cosine from 1e-4 to 1e-6 over V6C_ITERS. Starts from the shipped v6 of
each size (scripts/grow_srvgg.py at the same size = its RepSRVGG form). Returns at once;
logs in /content/v6c/train_<size>.log, checkpoints in experiments/thermal_v6c_<size>/.
Safe to run again after a lost VM: --auto_resume picks up an uploaded checkpoint + state.

V6C_KD=<w>: the distillation weight (default 0.5, as v6/v7 with v5's teacher).
"""
import os, pathlib, subprocess, sys
import torch, yaml

RE = pathlib.Path('/content/Real-ESRGAN')
W = pathlib.Path('/content/v6c')
RUNS = {'full': 64, 'medium': 48, 'lite': 32}
ITERS = int(os.environ.get('V6C_ITERS', 20000))
SAVE = int(os.environ.get('V6C_SAVE', 2500))
KD = float(os.environ.get('V6C_KD', 0.5))
TEACHER = W / 'init/teacher_v7_f64c24.pth'

os.chdir(RE)
gb = torch.cuda.get_device_properties(0).total_memory / 1024 ** 3
batch = 12 if gb >= 30 else 8
workers = max(2, (os.cpu_count() or 4) // len(RUNS))
for tag, feat in RUNS.items():
    name = f'thermal_v6c_{tag}'
    o = yaml.safe_load(open('options/05_burst_rep_x4.yml'))
    o['name'] = name
    o['network_g'].update(num_feat=feat, num_conv=10, num_in_ch=3)
    o['network_t'] = {'type': 'SRVGGBurst', 'num_in_ch': 3, 'num_out_ch': 1, 'num_feat': 64,
                      'num_conv': 24, 'upscale': 4, 'act_type': 'prelu'}
    o['path']['pretrain_network_g'] = f'experiments/pretrained_models/v6c_rep_init_{tag}.pth'
    o['path']['param_key_g'] = 'params'
    o['path']['pretrain_network_t'] = str(TEACHER)
    o['path']['param_key_t'] = 'params'
    # the teacher is never saved: on --auto_resume basicsr would look for net_t_<iter>.pth
    o['path']['ignore_resume_networks'] = ['network_t']
    o['train']['teacher_burst'] = True
    o['train']['distill_opt']['loss_weight'] = KD
    o['train']['scheduler'] = {'type': 'CosineAnnealingRestartLR', 'periods': [ITERS],
                               'restart_weights': [1], 'eta_min': 1e-6}
    t = o['datasets']['train']
    t['batch_size_per_gpu'], t['num_worker_per_gpu'] = batch, workers
    o['train']['total_iter'] = ITERS
    o['logger']['save_checkpoint_freq'] = SAVE
    o['logger']['print_freq'] = 100
    opt = RE / f'options/v6c_{tag}.yml'
    yaml.safe_dump(o, open(opt, 'w'), sort_keys=False)
    if (RE / 'experiments' / name / 'models' / f'net_g_{ITERS}.pth').exists():
        print(tag, 'already finished'); continue
    logf = open(W / f'train_{tag}.log', 'a')
    p = subprocess.Popen([sys.executable, 'realesrgan/train.py', '-opt', str(opt), '--auto_resume'],
                         cwd=RE, stdout=logf, stderr=subprocess.STDOUT, start_new_session=True,
                         env=dict(os.environ, PYTHONPATH=str(RE)))
    (W / f'train_{tag}.pid').write_text(str(p.pid))
    print(tag, f'{feat}/10', 'pid', p.pid, f'batch {batch} workers {workers} iters {ITERS} kd {KD}')
