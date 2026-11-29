# Offline PDF Toolkit delivery plan

To create android debug build in git
 - It will update automatically, because we already added the CI/CD pipeline

git tag v1.0.0
git push origin v1.0.0


./gradlew wasmJsBrowserDistribution
webApp/
└── build/
└── dist/
└── wasmJs/
└── productionExecutable/
├── index.html
├── *.js
├── *.wasm
└── resources/

git init
git add .
git commit -m "Initial commit"
git branch -M main
git remote add origin https://github.com/YOUR_USERNAME/my-website.git
git push -u origin main