/*
 * Copyright (C) 2008-2021 The Android Open Source Project,
 * Sean J. Barbeau
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.gpstest.ui.sky

import android.content.SharedPreferences
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RoundRectShape
import android.os.Build
import android.os.Bundle
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.MarginLayoutParams
import android.view.animation.Animation
import android.view.animation.Transformation
import android.widget.ImageView
import android.widget.RelativeLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Observer
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.android.gpstest.Application
import com.android.gpstest.Application.Companion.app
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.R
import com.android.gpstest.databinding.GpsSkyBinding
import com.android.gpstest.databinding.GpsSkyLegendCardBinding
import com.android.gpstest.databinding.GpsSkySignalMeterBinding
import com.android.gpstest.library.data.FixState
import com.android.gpstest.library.data.LocationRepository
import com.android.gpstest.library.data.OsnmaRepository
import com.android.gpstest.library.model.SatelliteMetadata
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.ui.SignalInfoViewModel
import com.android.gpstest.library.util.LibUIUtils
import com.android.gpstest.library.util.MathUtils
import com.android.gpstest.library.util.PreferenceUtil
import com.android.gpstest.library.util.PreferenceUtils
import com.android.gpstest.library.util.PreferenceUtils.clearGnssFilter
import com.android.gpstest.library.util.PreferenceUtils.gnssFilter
import com.android.gpstest.ui.status.Filter
import com.android.gpstest.ui.theme.AppTheme
import com.android.gpstest.view.GpsSkyView
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject
import kotlin.math.abs

@AndroidEntryPoint
class SkyFragment : Fragment() {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val viewModel: SignalInfoViewModel by activityViewModels()

    // Binding variables
    private var _binding: GpsSkyBinding? = null
    private val binding get() = _binding
    private lateinit var legendShapes: List<ImageView>
    private lateinit var meter: GpsSkySignalMeterBinding
    private lateinit var legend: GpsSkyLegendCardBinding

    // Animations for cn0 indicators
    private var cn0InViewAvgAnimation: Animation? = null
    var cn0UsedAvgAnimation: Animation? = null
    var cn0InViewAvgAnimationTextView: Animation? = null
    var cn0UsedAvgAnimationTextView: Animation? = null

    // Repository of location data that the service will observe, injected via Hilt
    @Inject
    lateinit var repository: LocationRepository

    // Galileo OSNMA state, to mark authenticated satellites
    @Inject
    lateinit var osnmaRepository: OsnmaRepository

    // Get a reference to the Job from the Flow so we can stop it from UI events
    private var gnssFlow: Job? = null
    private var sensorFlow: Job? = null

    // Preference listener that will cancel the above flows when the user turns off tracking via UI
    private val trackingListener: SharedPreferences.OnSharedPreferenceChangeListener =
        PreferenceUtil.newStopTrackingListener ({ onGnssStopped() }, prefs)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = GpsSkyBinding.inflate(inflater, container, false)
        val v = binding!!.root
        // Colori del cielo e della scala C/N0 sono semantici: niente inversione "force dark"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) v.isForceDarkAllowed = false
        meter = binding!!.skyCn0IndicatorCard.gpsSkySignalMeter
        legend = binding!!.skyLegendCard

        initFilterView(viewModel)

        initLegendViews()
        initCockpitStyle()
        initLegendToggle()

        Application.prefs.registerOnSharedPreferenceChangeListener(trackingListener)

        observeLocationUpdateStates()
        observeOsnma()

        return v
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    @ExperimentalCoroutinesApi
    private fun observeLocationUpdateStates() {
        repository.receivingLocationUpdates
            .flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
            .onEach {
                when (it) {
                    true -> onGnssStarted()
                    false -> onGnssStopped()
                }
            }
            .launchIn(lifecycleScope)
    }

    private fun observeOsnma() {
        osnmaRepository.state
            .flowWithLifecycle(viewLifecycleOwner.lifecycle, Lifecycle.State.STARTED)
            .onEach { state ->
                val marks = state.status?.takeIf { state.enabled }?.marks() ?: emptyMap()
                binding?.skyView?.setOsnmaMarks(marks)
            }
            .launchIn(viewLifecycleOwner.lifecycleScope)
    }

    @ExperimentalCoroutinesApi
    private fun observeGnssStatus() {
        val gnssStatusObserver = Observer<List<SatelliteStatus>> { statuses ->
            updateGnssStatus(statuses)
        }

        viewModel.filteredStatuses.observe(
            viewLifecycleOwner, gnssStatusObserver
        )
    }

    private fun observeGnssStates() {
        repository.fixState
            .flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
            .onEach {
                when (it) {
                    is FixState.Acquired -> onGnssFixAcquired()
                    is FixState.NotAcquired -> if (PreferenceUtils.isTrackingStarted(prefs)) onGnssFixLost()
                }
            }
            .launchIn(lifecycleScope)
    }

    @ExperimentalCoroutinesApi
    private fun observeSensorFlow() {
        if (sensorFlow?.isActive == true) {
            // If we're already observing updates, don't register again
            return
        }
        // Observe locations via Flow as they are generated by the repository
        sensorFlow = repository.getSensorUpdates()
            .flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
            .onEach {
                //Log.d(TAG, "Sky sensor: orientation ${it[0]}, tilt ${it[1]}")
                onOrientationChanged(it.values[0], it.values[1])
            }
            .launchIn(lifecycleScope)
    }

    private fun onGnssFixAcquired() {
        showHaveFix()
    }

    private fun onGnssFixLost() {
        showLostFix()
    }

    private fun updateGnssStatus(statuses: List<SatelliteStatus>) {
        binding?.skyView?.setStatus(statuses)
        updateCn0Avgs()
    }

    @ExperimentalCoroutinesApi
    private fun onGnssStarted() {
        binding?.skyView?.setStarted()
        // Activity or service is observing updates, so observe here too
        observeGnssStatus()
        observeGnssStates()
        observeSensorFlow()
    }

    private fun onGnssStopped() {
        // Cancel updates (Note that these are canceled via trackingListener preference listener
        // in the case where updates are stopped from the Activity UI switch).
        sensorFlow?.cancel()
        gnssFlow?.cancel()

        binding?.skyView?.setStopped()
        binding?.skyLock?.visibility = View.GONE
    }

    private fun onOrientationChanged(orientation: Double, tilt: Double) {
        // For performance reasons, only proceed if this fragment is visible
        // TODO - this is now deprecated and a no-op, update to newest code
        if (!userVisibleHint) {
            return
        }
        binding?.skyView?.onOrientationChanged(orientation, tilt)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun initFilterView(viewModel: SignalInfoViewModel) {
        binding!!.filterView.apply {
            // Dispose the Composition when the view's LifecycleOwner is destroyed
            setViewCompositionStrategy(DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                AppTheme(darkTheme = true) {
                    val allStatuses: List<SatelliteStatus> by viewModel.allStatuses.observeAsState(emptyList())
                    val satelliteMetadata: SatelliteMetadata by viewModel.filteredSatelliteMetadata.observeAsState(
                        SatelliteMetadata()
                    )
                    // Order of arguments seems to matter in below IF statement - it doesn't seem
                    // to recompose if gnssFilter().isNotEmpty() is first
                    if (allStatuses.isNotEmpty() && gnssFilter(app, prefs).isNotEmpty()) {
                        Filter(allStatuses.size, satelliteMetadata) { clearGnssFilter(app, prefs) }
                    }
                }
            }
            id = R.id.filter_view
        }
    }

    /**
     * Initialize the views in the C/N0 and Shape legends
     */
    private fun initLegendViews() {
        // Forme delle costellazioni nella legenda, tinte con InkSecondary
        legendShapes = listOf(
            legend.skyLegendCircle,
            legend.skyLegendSquare,
            legend.skyLegendPentagon,
            legend.skyLegendTriangle,
            legend.skyLegendHexagon1,
            legend.skyLegendOval,
            legend.skyLegendDiamond1,
            legend.skyLegendDiamond2,
            legend.skyLegendDiamond3,
            legend.skyLegendDiamond4,
            legend.skyLegendDiamond5,
            legend.skyLegendDiamond6,
            legend.skyLegendDiamond7,
            legend.skyLegendDiamond8,
            legend.skyLegendSummaryGps,
            legend.skyLegendSummaryGlonass,
            legend.skyLegendSummaryGalileo,
            legend.skyLegendSummaryBeidou,
            legend.skyLegendSummaryQzss,
            legend.skyLegendSummaryNavic,
            legend.skyLegendSummarySbas
        )
        for (v in legendShapes) {
            v.setColorFilter(GpsSkyView.INK_SECONDARY)
        }
    }

    /**
     * Applica la palette Aviation OLED alle parti View: barra C/N0 a gradiente semantico, chiave
     * dei cursori, chip FIX e icone di stato della legenda (stessa convenzione del cielo).
     */
    private fun initCockpitStyle() {
        val b = binding ?: return
        val ctx = requireContext()

        // Barra C/N0: rosso -> ambra -> verde, con le stesse soglie dei satelliti nel cielo
        meter.skyLegendCn0.background = cn0ScaleDrawable(dp(4f).toFloat())

        // Chiave dei due cursori nell'intestazione: pieno = in uso, contorno = ricevuti
        b.skyCn0IndicatorCard.gpsSkySignalTitle.apply {
            skyLegendCn0KeyUsed.background = pill(GpsSkyView.INK_SECONDARY, null)
            skyLegendCn0KeyInView.background = pill(GpsSkyView.SURFACE_1, GpsSkyView.INK_SECONDARY)
        }

        // Chip FIX: verde al 16 % con bordo al 55 % (come StatusChip)
        b.skyLock.background = pill(
            withAlpha(GpsSkyView.ACCENT_EMERALD, 0.16f),
            withAlpha(GpsSkyView.ACCENT_EMERALD, 0.55f)
        )

        // Icone di stato della legenda, disegnate come i simboli del cielo
        legend.skyLegendNotInView.setImageDrawable(
            oval(GpsSkyView.PLOT_BG, GpsSkyView.INK_DIM, dp(1.2f))
        )
        legend.skyLegendInView.setImageDrawable(
            oval(GpsSkyView.PLOT_BG, GpsSkyView.ACCENT_EMERALD, dp(1.7f))
        )
        legend.skyLegendUsedInFix.setImageDrawable(oval(GpsSkyView.ACCENT_EMERALD, null, 0))
        legend.skyLegendDualFrequency.setImageDrawable(
            LayerDrawable(
                arrayOf(
                    oval(android.graphics.Color.TRANSPARENT, GpsSkyView.ACCENT_AMBER, dp(1.4f)),
                    oval(GpsSkyView.ACCENT_EMERALD, null, 0)
                )
            ).apply { setLayerInset(1, dp(4f), dp(4f), dp(4f), dp(4f)) }
        )
        legend.skyLegendCn0Scale.background = cn0ScaleDrawable(dp(3f).toFloat())
        legend.skyLegendHeader.contentDescription = ctx.getString(R.string.sky_legend_title)
    }

    /** Legenda compatta di default: la riga riassuntiva apre e chiude i dettagli */
    private fun initLegendToggle() {
        val expanded = prefs.getBoolean(PREF_LEGEND_EXPANDED, false)
        applyLegendExpanded(expanded, animate = false)
        legend.skyLegendHeader.setOnClickListener {
            val now = legend.skyLegendDetails.visibility != View.VISIBLE
            prefs.edit().putBoolean(PREF_LEGEND_EXPANDED, now).apply()
            applyLegendExpanded(now, animate = true)
        }
    }

    private fun applyLegendExpanded(expanded: Boolean, animate: Boolean) {
        val b = binding ?: return
        if (animate) {
            TransitionManager.beginDelayedTransition(
                b.skyContent,
                AutoTransition().setDuration(LibUIUtils.ANIMATION_DURATION_SHORT_MS.toLong())
            )
            legend.skyLegendExpand.animate()
                .rotation(if (expanded) 180f else 0f)
                .setDuration(LibUIUtils.ANIMATION_DURATION_SHORT_MS.toLong())
                .setInterpolator(FastOutSlowInInterpolator())
                .start()
        } else {
            legend.skyLegendExpand.rotation = if (expanded) 180f else 0f
        }
        legend.skyLegendDetails.visibility = if (expanded) View.VISIBLE else View.GONE
        legend.skyLegendHeader.stateDescriptionCompat(expanded)
        if (expanded && animate) {
            // A transizione finita porta in vista la legenda appena aperta (il cielo scorre su)
            b.root.postDelayed({
                val bb = binding ?: return@postDelayed
                val scroll = bb.root as? android.widget.ScrollView ?: return@postDelayed
                val card = bb.skyLegendCard.root
                val target = card.top + card.height - scroll.height + dp(20f)
                if (target > scroll.scrollY) scroll.smoothScrollTo(0, minOf(target, card.top))
            }, LibUIUtils.ANIMATION_DURATION_SHORT_MS + 60L)
        }
    }

    private fun View.stateDescriptionCompat(expanded: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            stateDescription = if (expanded) "Aperta" else "Chiusa"
        }
    }

    private fun dp(value: Float): Int = LibUIUtils.dpToPixels(Application.app, value)

    private fun withAlpha(color: Int, alpha: Float): Int =
        (color and 0x00FFFFFF) or ((alpha * 255).toInt() shl 24)

    /** Pillola arrotondata con riempimento e bordo opzionale (1 dp) */
    private fun pill(fill: Int, stroke: Int?): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(100f).toFloat()
        setColor(fill)
        if (stroke != null) setStroke(dp(1f), stroke)
    }

    private fun oval(fill: Int, stroke: Int?, strokePx: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (stroke != null) setStroke(strokePx, stroke)
        }

    /** Rettangolo arrotondato con il gradiente della scala C/N0 */
    private fun cn0ScaleDrawable(radius: Float): ShapeDrawable {
        val radii = FloatArray(8) { radius }
        return ShapeDrawable(RoundRectShape(radii, null, null)).apply {
            val colors = GpsSkyView.cn0GradientColors()
            val positions = GpsSkyView.cn0GradientPositions()
            shaderFactory = object : ShapeDrawable.ShaderFactory() {
                override fun resize(width: Int, height: Int): Shader =
                    LinearGradient(
                        0f, 0f, width.toFloat(), 0f, colors, positions,
                        Shader.TileMode.CLAMP
                    )
            }
        }
    }

    private fun updateCn0Avgs() {
        if (binding == null) {
            return
        }
        // Based on the avg C/N0 for "in view" and "used" satellites the left margins need to be adjusted accordingly
        val meterWidthPx = (Application.app.resources.getDimension(R.dimen.cn0_meter_width)
            .toInt()
                - LibUIUtils.dpToPixels(Application.app, 7.0f)) // Reduce width for padding
        val minIndicatorMarginPx = Application.app.resources
            .getDimension(R.dimen.cn0_indicator_min_left_margin).toInt()
        val maxIndicatorMarginPx = meterWidthPx + minIndicatorMarginPx
        val minTextViewMarginPx = Application.app.resources
            .getDimension(R.dimen.cn0_textview_min_left_margin).toInt()
        val maxTextViewMarginPx = meterWidthPx + minTextViewMarginPx

        // Calculate normal offsets for avg in view satellite C/N0 value TextViews
        var leftInViewTextViewMarginPx: Int? = null
        if (MathUtils.isValidFloat(binding!!.skyView.cn0InViewAvg)) {
            leftInViewTextViewMarginPx = LibUIUtils.cn0ToTextViewLeftMarginPx(
                binding!!.skyView.cn0InViewAvg,
                minTextViewMarginPx, maxTextViewMarginPx
            )
        }

        // Calculate normal offsets for avg used satellite C/N0 value TextViews
        var leftUsedTextViewMarginPx: Int? = null
        if (MathUtils.isValidFloat(binding!!.skyView.cn0UsedAvg)) {
            leftUsedTextViewMarginPx = LibUIUtils.cn0ToTextViewLeftMarginPx(
                binding!!.skyView.cn0UsedAvg,
                minTextViewMarginPx, maxTextViewMarginPx
            )
        }

        // Se le due pillole si sovrapporrebbero, le allontaniamo simmetricamente attorno al punto
        // medio: i cursori triangolari restano sul valore esatto, solo le etichette si scostano
        if (leftInViewTextViewMarginPx != null && leftUsedTextViewMarginPx != null) {
            val inViewW = meter.cn0TextInView.cn0TextInView.width.takeIf { it > 0 } ?: dp(40f)
            val usedW = meter.cn0TextUsed.cn0TextUsed.width.takeIf { it > 0 } ?: dp(40f)
            val minSep = (inViewW + usedW) / 2 + dp(4f)
            val distance = abs(leftInViewTextViewMarginPx - leftUsedTextViewMarginPx)
            if (distance < minSep) {
                val mid = (leftInViewTextViewMarginPx + leftUsedTextViewMarginPx) / 2
                if (leftInViewTextViewMarginPx <= leftUsedTextViewMarginPx) {
                    leftInViewTextViewMarginPx = mid - minSep / 2
                    leftUsedTextViewMarginPx = mid + (minSep - minSep / 2)
                } else {
                    leftUsedTextViewMarginPx = mid - minSep / 2
                    leftInViewTextViewMarginPx = mid + (minSep - minSep / 2)
                }
            }
        }

        // Define paddings used for TextViews
        val pSides = LibUIUtils.dpToPixels(Application.app, 7f)
        val pTopBottom = LibUIUtils.dpToPixels(Application.app, 4f)

        // Set avg C/N0 of satellites in view of device
        if (MathUtils.isValidFloat(binding!!.skyView.cn0InViewAvg)) {
            meter.cn0TextInView.cn0TextInView.text =
                String.format("%.1f", binding!!.skyView.cn0InViewAvg)

            // Ricevuti: pillola a contorno nel colore della scala, testo dello stesso colore
            val color = binding!!.skyView.getSatelliteColor(binding!!.skyView.cn0InViewAvg)
            meter.cn0TextInView.cn0TextInView.background = pill(GpsSkyView.SURFACE_2, color)
            meter.cn0TextInView.cn0TextInView.setTextColor(color)

            // Set padding
            meter.cn0TextInView.cn0TextInView.setPadding(pSides, pTopBottom, pSides, pTopBottom)

            // Cursore dei ricevuti: neutro, per distinguerlo da quello dei satelliti in uso
            meter.cn0IndicatorInView.setColorFilter(GpsSkyView.INK_SECONDARY)

            // Set position and visibility of TextView
            if (meter.cn0TextInView.cn0TextInView.visibility == View.VISIBLE) {
                animateCn0Indicator(
                    meter.cn0TextInView.cn0TextInView,
                    leftInViewTextViewMarginPx!!,
                    cn0InViewAvgAnimationTextView
                )
            } else {
                val lp =
                    meter.cn0TextInView.cn0TextInView.layoutParams as RelativeLayout.LayoutParams
                lp.setMargins(
                    leftInViewTextViewMarginPx!!,
                    lp.topMargin,
                    lp.rightMargin,
                    lp.bottomMargin
                )
                meter.cn0TextInView.cn0TextInView.layoutParams = lp
                meter.cn0TextInView.cn0TextInView.visibility = View.VISIBLE
            }

            // Set position and visibility of indicator
            val leftIndicatorMarginPx = LibUIUtils.cn0ToIndicatorLeftMarginPx(
                binding!!.skyView.cn0InViewAvg,
                minIndicatorMarginPx, maxIndicatorMarginPx
            )

            // If the view is already visible, animate to the new position.  Otherwise just set the position and make it visible
            if (meter.cn0IndicatorInView.visibility == View.VISIBLE) {
                animateCn0Indicator(
                    meter.cn0IndicatorInView,
                    leftIndicatorMarginPx,
                    cn0InViewAvgAnimation
                )
            } else {
                val lp = meter.cn0IndicatorInView.layoutParams as RelativeLayout.LayoutParams
                lp.setMargins(leftIndicatorMarginPx, lp.topMargin, lp.rightMargin, lp.bottomMargin)
                meter.cn0IndicatorInView.layoutParams = lp
                meter.cn0IndicatorInView.visibility = View.VISIBLE
            }
        } else {
            meter.cn0TextInView.cn0TextInView.text = ""
            meter.cn0TextInView.cn0TextInView.visibility = View.INVISIBLE
            meter.cn0IndicatorInView.visibility = View.INVISIBLE
        }

        // Set avg C/N0 of satellites used in fix
        if (MathUtils.isValidFloat(binding!!.skyView.cn0UsedAvg)) {
            meter.cn0TextUsed.cn0TextUsed.text = String.format("%.1f", binding!!.skyView.cn0UsedAvg)
            // In uso: pillola piena nel colore della scala, testo scuro
            val color = binding!!.skyView.getSatelliteColor(binding!!.skyView.cn0UsedAvg)
            meter.cn0TextUsed.cn0TextUsed.background = pill(color, null)
            meter.cn0TextUsed.cn0TextUsed.setTextColor(GpsSkyView.BG_DEEP)

            // Set padding
            meter.cn0TextUsed.cn0TextUsed.setPadding(pSides, pTopBottom, pSides, pTopBottom)

            // Cursore dei satelliti in uso nel colore della scala
            meter.cn0IndicatorUsed.setColorFilter(color)

            // Set position and visibility of TextView
            if (meter.cn0TextUsed.cn0TextUsed.visibility == View.VISIBLE) {
                animateCn0Indicator(
                    meter.cn0TextUsed.cn0TextUsed,
                    leftUsedTextViewMarginPx!!,
                    cn0UsedAvgAnimationTextView
                )
            } else {
                val lp = meter.cn0TextUsed.cn0TextUsed.layoutParams as RelativeLayout.LayoutParams
                lp.setMargins(
                    leftUsedTextViewMarginPx!!,
                    lp.topMargin,
                    lp.rightMargin,
                    lp.bottomMargin
                )
                meter.cn0TextUsed.cn0TextUsed.layoutParams = lp
                meter.cn0TextUsed.cn0TextUsed.visibility = View.VISIBLE
            }

            // Set position and visibility of indicator
            val leftMarginPx = LibUIUtils.cn0ToIndicatorLeftMarginPx(
                binding!!.skyView.cn0UsedAvg,
                minIndicatorMarginPx, maxIndicatorMarginPx
            )

            // If the view is already visible, animate to the new position.  Otherwise just set the position and make it visible
            if (meter.cn0IndicatorUsed.visibility == View.VISIBLE) {
                animateCn0Indicator(meter.cn0IndicatorUsed, leftMarginPx, cn0UsedAvgAnimation)
            } else {
                val lp = meter.cn0IndicatorUsed.layoutParams as RelativeLayout.LayoutParams
                lp.setMargins(leftMarginPx, lp.topMargin, lp.rightMargin, lp.bottomMargin)
                meter.cn0IndicatorUsed.layoutParams = lp
                meter.cn0IndicatorUsed.visibility = View.VISIBLE
            }
        } else {
            meter.cn0TextUsed.cn0TextUsed.text = ""
            meter.cn0TextUsed.cn0TextUsed.visibility = View.INVISIBLE
            meter.cn0IndicatorUsed.visibility = View.INVISIBLE
        }
    }

    /**
     * Animates a C/N0 indicator view from it's current location to the provided left margin location (in pixels)
     * @param v view to animate
     * @param goalLeftMarginPx the new left margin for the view that the view should animate to in pixels
     * @param animation Animation to use for the animation
     */
    private fun animateCn0Indicator(v: View?, goalLeftMarginPx: Int, animation: Animation?) {
        if (v == null) {
            return
        }
        var mutableAnimation = animation
        mutableAnimation?.reset()
        val p = v.layoutParams as MarginLayoutParams
        val currentMargin = p.leftMargin
        mutableAnimation = object : Animation() {
            override fun applyTransformation(interpolatedTime: Float, t: Transformation) {
                val newLeft: Int = if (goalLeftMarginPx > currentMargin) {
                    currentMargin + (abs(currentMargin - goalLeftMarginPx)
                            * interpolatedTime).toInt()
                } else {
                    currentMargin - (abs(currentMargin - goalLeftMarginPx)
                            * interpolatedTime).toInt()
                }
                LibUIUtils.setMargins(
                    v,
                    newLeft,
                    p.topMargin,
                    p.rightMargin,
                    p.bottomMargin
                )
            }
        }
        // C/N0 updates every second, so animation of 300ms (https://material.io/guidelines/motion/duration-easing.html#duration-easing-common-durations)
        // wit FastOutSlowInInterpolator recommended by Material Design spec easily finishes in time for next C/N0 update
        mutableAnimation.setDuration(300)
        mutableAnimation.setInterpolator(FastOutSlowInInterpolator())
        v.startAnimation(mutableAnimation)
    }

    private fun showHaveFix() {
        binding?.let { LibUIUtils.showViewWithAnimation(it.skyLock, LibUIUtils.ANIMATION_DURATION_SHORT_MS) }
    }

    private fun showLostFix() {
        binding?.let { LibUIUtils.hideViewWithAnimation(it.skyLock, LibUIUtils.ANIMATION_DURATION_SHORT_MS) }
    }

    companion object {
        const val TAG = "GpsSkyFragment"

        /** Stato aperto/chiuso della legenda, ricordato fra le sessioni */
        private const val PREF_LEGEND_EXPANDED = "pref_key_sky_legend_expanded"
    }
}
