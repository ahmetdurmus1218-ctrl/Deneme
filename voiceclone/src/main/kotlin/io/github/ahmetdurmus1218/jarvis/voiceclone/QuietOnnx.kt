package io.github.ahmetdurmus1218.jarvis.voiceclone

import ai.onnxruntime.OrtEnvironment

/** ONNX Runtime with its usage events switched off (its official Windows build hands them to Windows otherwise, D147). */
fun quietOnnx(): OrtEnvironment = OrtEnvironment.getEnvironment().also { it.setTelemetry(false) }
