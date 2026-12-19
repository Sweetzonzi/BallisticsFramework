"""Generate the Minecraft 1.20.1 Forge GameTest arena with nbtlib."""
import gzip
from pathlib import Path

from nbtlib import File
from nbtlib.tag import Compound, Int, List, String


def generate_arena():
    blocks = List[Compound]()
    for y in range(3):
        for z in range(5):
            for x in range(5):
                blocks.append(Compound({
                    'pos': List[Int]([x, y, z]),
                    'state': Int(0 if y == 0 else 1),
                }))

    return File({
        'DataVersion': Int(3465),
        'size': List[Int]([5, 3, 5]),
        'palette': List[Compound]([
            Compound({'Name': String('minecraft:stone_bricks')}),
            Compound({'Name': String('minecraft:air')}),
        ]),
        'blocks': blocks,
        'entities': List[Compound](),
    })


if __name__ == '__main__':
    target = Path(__file__).resolve().parent / 'src/main/resources/data/ballistics_framework/structures/empty_arena.nbt'
    target.parent.mkdir(parents=True, exist_ok=True)
    # Omit timestamps and local names so repeated runs produce identical files.
    with target.open('wb') as output, gzip.GzipFile(filename='', mode='wb', fileobj=output, mtime=0) as stream:
        generate_arena().write(stream)
    print(f'Generated {target} ({target.stat().st_size} bytes)')
