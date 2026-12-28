import { createFileRoute, Link } from '@tanstack/react-router';
import { HomeLayout } from 'fumadocs-ui/layouts/home';
import { Button } from '@/components/ui/button';
import { baseOptions } from '@/lib/layout.shared';

export const Route = createFileRoute('/')({
  component: Home,
});

const script = `public class CollectBot implements Bot {
    public void play(Game game) {
        while (true) {
            var items = game.droppedItems(16);
            if (items.isEmpty()) return;
            game.walkTo(items.getFirst().blockPosition());
            game.waitFor(40, () -> !items.getFirst().isAlive());
        }
    }
}`;

function Home() {
  return (
    <HomeLayout {...baseOptions()}>
      <div className="mx-auto flex w-full max-w-4xl flex-1 flex-col gap-8 px-6 py-16">
        <div className="flex flex-col gap-4">
          <h1 className="text-4xl font-semibold tracking-tight text-balance">Script your own player in Java or Kotlin</h1>
          <p className="max-w-2xl text-lg text-muted-foreground">
            BotLab is a client mod for Minecraft 26.3 on Fabric. Write a script, reload it while the game runs, and watch
            your character play it.
          </p>
          <div className="flex gap-3">
            <Button asChild size="lg">
              <Link to="/docs/$" params={{ _splat: '' }}>
                Get started
              </Link>
            </Button>
            <Button asChild size="lg" variant="outline">
              <Link to="/docs/$" params={{ _splat: 'api' }}>
                What scripts can do
              </Link>
            </Button>
          </div>
        </div>
        <img
          src="/collect.png"
          alt="The example script walking around a wall to fetch diamonds, with BotLab's panel in the corner"
          width={1280}
          height={720}
          className="rounded-lg border"
        />
        <pre className="overflow-x-auto rounded-lg border bg-card p-4 text-sm leading-6">
          <code>{script}</code>
        </pre>
      </div>
    </HomeLayout>
  );
}
