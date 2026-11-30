config.output.chunkFilename = "[contenthash].js";

config.plugins.push({
	apply(compiler) {
		const { Compilation, sources } = compiler.webpack;
		compiler.hooks.thisCompilation.tap("IndexHtml", (compilation) => {
			compilation.hooks.processAssets.tap(
				{ name: "IndexHtml", stage: Compilation.PROCESS_ASSETS_STAGE_ADDITIONAL },
				() => {
					const entryScript = compilation.entrypoints.get("main").getFiles().find((file) => file.endsWith(".js"));
					compilation.emitAsset("index.html", new sources.RawSource(renderIndexHtml(entryScript)));
				},
			);
		});
	},
});

function renderIndexHtml(entryScript) {
	return `<!doctype html>
<html lang="en">
<head>
	<meta charset="utf-8">
	<base href="/">
	<meta name="viewport" content="width=device-width, initial-scale=1">
	<title>Vantage</title>
	<link rel="icon" href="icon.svg">
	<style>html, body { margin: 0; height: 100%; background: #242424; }</style>
	<script type="application/javascript" src="${entryScript}"></script>
</head>
<body></body>
</html>
`;
}
