Drop a binary glTF named car.glb in this folder to replace the procedural player car.

  - under 100k triangles, textures embedded and no larger than 2048 x 2048
  - +Y up, nose toward +Z (glTF convention); it is centred and scaled to 4.4 m automatically
  - optional nodes wheel_fl, wheel_fr, wheel_rl, wheel_rr are spun / steered
  - optional materials whose name contains "tail" or "brake" glow under braking

A sample model is provided: cp tools/sample-car/car.glb app/src/main/assets/models/car.glb

Without car.glb the game uses the mesh built in vehicle/CarMeshFactory.kt.
See section 6 of the top-level README.md.
